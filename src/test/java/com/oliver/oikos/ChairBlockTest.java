package com.oliver.oikos;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.fluid.FluidState;
import net.minecraft.item.BlockItem;
import net.minecraft.registry.Registries;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.EmptyBlockView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.oliver.oikos.ChairBlock.HALF;
import static com.oliver.oikos.ChairBlock.TUCKED;
import static net.minecraft.block.HorizontalFacingBlock.FACING;
import static net.minecraft.block.enums.DoubleBlockHalf.LOWER;
import static net.minecraft.block.enums.DoubleBlockHalf.UPPER;
import static org.junit.jupiter.api.Assertions.*;

class ChairBlockTest {
    @BeforeAll
    static void register() {
        BookshelfBlockTest.registerFurniture();
    }

    @Test
    void allDesignsUseTheMatchingItemAndShareCollisionBetweenWoods() {
        assertEquals(15, Oikos.CHAIRS.size());
        for (String design : List.of("klismos", "thronos", "georgian", "gothic", "shell")) {
            var walnut = registered("walnut", design);
            var oak = registered("oak", design);
            for (var state : walnut.getStateManager().getStates()) {
                var matching = oak.getDefaultState().with(FACING, state.get(FACING))
                        .with(HALF, state.get(HALF)).with(TUCKED, state.get(TUCKED));
                assertSame(state.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN),
                        matching.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN));
            }
        }
    }

    private static ChairBlock registered(String wood, String design) {
        var id = Identifier.of("oikos", wood + "_" + design + "_chair");
        var block = assertInstanceOf(ChairBlock.class, Registries.BLOCK.get(id));
        assertTrue(Oikos.CHAIRS.contains(block));
        assertEquals(wood, block.wood());
        assertEquals(design, block.design());
        assertEquals(id.getPath(), block.path());
        assertSame(block, assertInstanceOf(BlockItem.class, Registries.ITEM.get(id)).getBlock());
        return block;
    }

    @Test
    void chairsFaceThePlacerAndRotateWithStructures() {
        for (var block : Oikos.CHAIRS) {
            assertEquals(16, block.getStateManager().getStates().size());
            for (Direction player : Direction.Type.HORIZONTAL) {
                var state = block.placement(EmptyBlockView.INSTANCE, BlockPos.ORIGIN, player, Direction.UP);
                assertEquals(LOWER, state.get(HALF));
                assertFalse(state.get(TUCKED));
                var front = player.getOpposite();
                assertEquals(front, state.get(FACING));
            }
            for (var state : block.getStateManager().getStates()) {
                var front = state.get(FACING);
                assertFalse(state.isOpaque());
                assertFalse(state.hasBlockEntity());
                for (var rotation : BlockRotation.values()) {
                    assertSame(state.with(FACING, rotation.rotate(front)), state.rotate(rotation));
                }
                for (var mirror : BlockMirror.values()) {
                    assertSame(state.with(FACING, mirror.apply(front)), state.mirror(mirror));
                }
            }
        }
    }

    @Test
    void onlyTheTwoHalvesOfOneChairChangeFacingOrBreakTogether() {
        var base = BlockPos.ORIGIN;
        var air = Blocks.AIR.getDefaultState();
        for (var chair : Oikos.CHAIRS) {
            for (var state : chair.getStateManager().getStates()) {
                boolean lower = state.get(HALF) == LOWER;
                var side = lower ? Direction.UP : Direction.DOWN;
                var other = base.offset(side);
                var partner = state.with(HALF, lower ? UPPER : LOWER);
                var rotated = partner.rotate(BlockRotation.CLOCKWISE_90);
                assertSame(state, state.getStateForNeighborUpdate(side, partner, null, base, other));
                assertSame(state.rotate(BlockRotation.CLOCKWISE_90),
                        state.getStateForNeighborUpdate(side, rotated, null, base, other));
                assertSame(state.cycle(TUCKED),
                        state.getStateForNeighborUpdate(side, partner.cycle(TUCKED), null, base, other));
                var outside = side.getOpposite();
                assertSame(state, state.getStateForNeighborUpdate(outside, air, null, base, base.offset(outside)));
                assertSame(air, state.getStateForNeighborUpdate(side, air, null, base, other));
                assertSame(air, state.getStateForNeighborUpdate(side, state, null, base, other));
            }
        }
    }

    private static double height(ChairBlock chair) {
        return chair.design().equals("shell") ? 79.0 / 64 : 1.5;
    }

    private static final class Room implements BlockView {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();
        public int getBottomY() { return -64; }
        public int getHeight() { return 384; }
        public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.getDefaultState()); }
    }

    @Test
    void tuckingEitherHalfFitsEveryTableAndRemovingItRestoresTheChair() {
        assertEquals(9, Oikos.TABLES.size());
        var base = new BlockPos(-16, 63, 15);
        var air = Blocks.AIR.getDefaultState();
        for (var chair : Oikos.CHAIRS) for (Direction front : Direction.Type.HORIZONTAL) {
            var room = new Room();
            var tablePos = base.offset(front);
            var side = front.getOpposite();
            var player = front.rotateYClockwise();
            var lower = chair.getDefaultState().with(FACING, front);
            var upper = lower.with(HALF, UPPER);
            assertFalse(ChairBlock.canTuck(room, base, lower));
            room.blocks.put(tablePos, Blocks.OAK_PLANKS.getDefaultState());
            assertFalse(ChairBlock.canTuck(room, base.up(), upper));
            assertEquals(player.getOpposite(), chair.placement(room, base, player, side).get(FACING));
            var tucked = lower.with(TUCKED, true);
            float distance = (chair.design().equals("thronos") ? 5 : 26) / 64f;
            for (var part : List.of(lower, upper)) {
                var pos = part == lower ? base : base.up();
                var moved = part.cycle(TUCKED);
                assertEquals(0f, ChairBlock.travel(part));
                assertEquals(distance, ChairBlock.travel(moved));
                var expected = part.getOutlineShape(room, pos)
                        .offset(front.getOffsetX() * distance, 0, front.getOffsetZ() * distance);
                assertEquals(expected.getBoundingBoxes(), moved.getOutlineShape(room, pos).getBoundingBoxes());
                assertEquals(expected.getBoundingBoxes(), moved.getCollisionShape(room, pos).getBoundingBoxes());
            }
            // Sweep each component of the lower half along the whole slide.
            // Testing the end pose alone would miss feet crossing a table leg.
            var swept = lower.getCollisionShape(room, base).getBoundingBoxes().stream()
                    .map(box -> box.stretch(front.getOffsetX() * distance, 0, front.getOffsetZ() * distance))
                    .toList();
            for (var table : Oikos.TABLES) {
                var top = table.getDefaultState();
                var coffee = top.with(TableBlock.HEIGHT, TableBlock.Height.LOW);
                room.blocks.put(tablePos, coffee);
                assertFalse(ChairBlock.canTuck(room, base, lower));
                assertFalse(ChairBlock.canTuck(room, base.up(), upper));
                assertSame(lower, tucked.getStateForNeighborUpdate(front, coffee, null, base, tablePos));
                room.blocks.put(tablePos, top);
                assertSame(lower, chair.placement(room, base, player, side));
                assertTrue(ChairBlock.canTuck(room, base, lower));
                assertTrue(ChairBlock.canTuck(room, base.up(), upper));
                var properties = chair.getStateManager().getProperties();
                assertEquals(List.of(FACING, TUCKED), DebugStickProperties.visible(properties, lower, room, base));
                assertEquals(List.of(FACING, TUCKED), DebugStickProperties.visible(properties, upper, room, base.up()));
                assertSame(tucked, tucked.getStateForNeighborUpdate(front, top, null, base, tablePos));
                var shape = top.getCollisionShape(room, tablePos).offset(front.getOffsetX(), 0, front.getOffsetZ());
                assertFalse(VoxelShapes.matchesAnywhere(shape, tucked.getCollisionShape(room, base),
                        BooleanBiFunction.AND), chair.path() + " overlaps " + table.path());
                for (var part : shape.getBoundingBoxes()) {
                    assertFalse(swept.stream().anyMatch(part::intersects),
                            () -> chair.path() + " cannot slide under " + table.path());
                }
            }
            assertSame(lower, tucked.getStateForNeighborUpdate(front, air, null, base, tablePos));
            assertSame(upper, upper.cycle(TUCKED).getStateForNeighborUpdate(Direction.DOWN, lower, null, base.up(), base));
        }
    }

    @Test
    void onlyAMatchingSecondItemCanRaiseTheClickedCoffeeTable() {
        for (var table : Oikos.TABLES) {
            var full = table.getDefaultState();
            var low = full.with(TableBlock.HEIGHT, TableBlock.Height.LOW);
            for (var other : Oikos.TABLES) {
                var item = other.asItem().getDefaultStack();
                for (var face : Direction.values()) {
                    assertEquals(other == table && face == Direction.UP, TableBlock.canRaise(low, item, face, true, false));
                    assertFalse(TableBlock.canRaise(low, item, face, true, true));
                    assertFalse(TableBlock.canRaise(low, item, face, false, false));
                    assertFalse(TableBlock.canRaise(low, item, face, false, true));
                    assertFalse(TableBlock.canRaise(full, item, face, true, false));
                    assertFalse(TableBlock.canRaise(full, item, face, true, true));
                }
            }
        }
    }

    @Test
    void onlyPerpendicularChairsSharingTheSameCornerCompeteForSpace() {
        var room = new Room();
        var table = BlockPos.ORIGIN;
        room.blocks.put(table, Oikos.TABLES.get(0).getDefaultState());
        var chair = registered("oak", "shell").getDefaultState().with(FACING, Direction.NORTH);
        var throne = registered("walnut", "thronos").getDefaultState().with(FACING, Direction.NORTH);
        for (Direction side : List.of(Direction.EAST, Direction.WEST, Direction.NORTH)) {
            var other = table.offset(side);
            var occupied = chair.with(FACING, side.getOpposite()).with(TUCKED, true);
            room.blocks.put(other, occupied);
            assertEquals(side == Direction.NORTH, ChairBlock.canTuck(room, table.south(), chair));
            assertTrue(ChairBlock.canTuck(room, table.south(), throne));
            room.blocks.put(other, occupied.with(TUCKED, false));
            assertTrue(ChairBlock.canTuck(room, table.south(), chair));
            room.blocks.put(other, throne.with(FACING, side.getOpposite()).with(TUCKED, true));
            assertTrue(ChairBlock.canTuck(room, table.south(), chair));
            room.blocks.remove(other);
        }
    }

    @Test
    void playerCanTargetTheCrestInTheUpperCell() {
        var pos = BlockPos.ORIGIN.up();
        for (var chair : Oikos.CHAIRS) {
            // On the thronos, the highest points are the two finials.
            double side = chair.design().equals("thronos") ? 25.5 / 64 : 0;
            for (Direction front : Direction.Type.HORIZONTAL) {
                var state = chair.getDefaultState().with(FACING, front).with(HALF, UPPER);
                var shape = state.getOutlineShape(EmptyBlockView.INSTANCE, pos);
                var aim = new Vec3d(.5, height(chair) - .01, .5).offset(front.rotateYClockwise(), side);
                var hit = shape.raycast(aim.offset(front, 1), aim.offset(front, -1), pos);
                assertNotNull(hit, chair::path);
                assertEquals(pos, hit.getBlockPos());
                assertEquals(front, hit.getSide());
                var above = aim.add(0, .02, 0);
                assertNull(shape.raycast(above.offset(front, 1), above.offset(front, -1), pos));
            }
        }
    }

    @Test
    void collisionAndSelectionFollowTheSeatFeetAndBackOfEachDesign() {
        for (var chair : Oikos.CHAIRS) {
            for (Direction front : Direction.Type.HORIZONTAL) {
                var boxes = new ArrayList<Box>();
                for (var half : DoubleBlockHalf.values()) {
                    var state = chair.getDefaultState().with(FACING, front).with(HALF, half);
                    int offset = half == LOWER ? 0 : 1;
                    var pos = BlockPos.ORIGIN.up(offset);
                    var outline = state.getOutlineShape(EmptyBlockView.INSTANCE, pos);
                    var collision = state.getCollisionShape(EmptyBlockView.INSTANCE, pos);
                    assertEquals(outline.getBoundingBoxes(), collision.getBoundingBoxes());
                    var bounds = outline.getBoundingBox();
                    assertEquals(0, bounds.minY);
                    assertEquals(offset == 0 ? 1 : height(chair) - 1, bounds.maxY);
                    assertTrue(bounds.minX > 0 && bounds.minZ > 0 && bounds.maxX < 1 && bounds.maxZ < 1);
                    for (var box : collision.getBoundingBoxes()) boxes.add(box.offset(0, offset, 0));
                }
                assertFalse(contains(boxes, front, 32, 18, 32));
                int seat = chair.design().equals("shell") ? 40 : 45;
                assertTrue(contains(boxes, front, 32, seat - .1, 32));
                assertFalse(contains(boxes, front, 32, seat + .1, 32));
                assertFalse(contains(boxes, front, 32, 86, 10));
                switch (chair.design()) {
                    case "klismos" -> {
                        feet(boxes, front, 10, 3, 57);
                        assertTrue(contains(boxes, front, 32, 86, 57));
                        assertTrue(contains(boxes, front, 32, 95.5, 61));
                        assertFalse(contains(boxes, front, 10, 95.5, 61));
                        assertFalse(contains(boxes, front, 32, 60, 48));
                        for (int x : new int[]{10, 54}) assertTrue(contains(boxes, front, x, 60, 48));
                    }
                    case "thronos" -> {
                        feet(boxes, front, 8, 9, 54);
                        for (int x : new int[]{8, 56}) {
                            assertTrue(contains(boxes, front, x, 60, 32));
                            assertFalse(contains(boxes, front, x, 51, 32));
                            assertTrue(contains(boxes, front, x, 93, 58));
                        }
                        assertTrue(contains(boxes, front, 32, 87, 58));
                    }
                    case "georgian" -> {
                        feet(boxes, front, 11, 5, 56);
                        assertTrue(contains(boxes, front, 32, 52, 50));
                        assertFalse(contains(boxes, front, 32, 68, 53));
                        assertTrue(contains(boxes, front, 39, 68, 53));
                        assertTrue(contains(boxes, front, 32, 95, 57));
                    }
                    case "gothic" -> {
                        feet(boxes, front, 10, 8, 49);
                        assertTrue(contains(boxes, front, 32, 6, 49));
                        assertTrue(contains(boxes, front, 32, 56, 50));
                        assertFalse(contains(boxes, front, 41, 56, 50));
                        assertFalse(contains(boxes, front, 32, 79, 53));
                        assertTrue(contains(boxes, front, 32, 95, 56));
                        assertFalse(contains(boxes, front, 18, 95, 56));
                    }
                    case "shell" -> {
                        feet(boxes, front, 9, 5, 54);
                        assertTrue(contains(boxes, front, 32, 42.9, 6));
                        assertFalse(contains(boxes, front, 32, 43.1, 6));
                        assertTrue(contains(boxes, front, 32, 48, 54));
                        assertFalse(contains(boxes, front, 15, 48, 54));
                        assertTrue(contains(boxes, front, 15, 63.9, 54));
                        assertTrue(contains(boxes, front, 15, 64.1, 54));
                        assertTrue(contains(boxes, front, 32, 78, 59));
                        assertFalse(contains(boxes, front, 32, 80, 59));
                    }
                    default -> fail("Missing shape check for " + chair.path());
                }
            }
        }
    }

    private static void feet(List<Box> boxes, Direction front, int left, int toe, int heel) {
        for (int x : new int[]{left, 64 - left}) {
            assertTrue(contains(boxes, front, x, 1, toe));
            assertTrue(contains(boxes, front, x, 1, heel));
        }
    }

    private static boolean contains(List<Box> boxes, Direction front, double x, double y, double z) {
        var point = new Vec3d(.5, y / 64, .5).offset(front, (32 - z) / 64)
                .offset(front.rotateYClockwise(), (x - 32) / 64);
        return boxes.stream().anyMatch(box -> box.contains(point));
    }
}
