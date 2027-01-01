package com.oliver.oikos;

import net.minecraft.block.BedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockRenderType;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.enums.BedPart;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.fluid.FluidState;
import net.minecraft.item.BlockItem;
import net.minecraft.registry.Registries;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import net.minecraft.world.WorldAccess;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.oliver.oikos.BedroomFurniture.Run;
import static com.oliver.oikos.BedroomFurniture.run;
import static com.oliver.oikos.FourPosterBedBlock.*;
import static org.junit.jupiter.api.Assertions.*;

class BedroomBlockTest {
    @BeforeAll
    static void register() {
        BookshelfBlockTest.registerFurniture();
    }

    private static final class Room implements BlockView {
        private final Map<BlockPos, BlockState> blocks = new HashMap<>();

        public int getBottomY() { return -64; }
        public int getHeight() { return 384; }
        public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.getDefaultState()); }

        // Propagate shape updates to the rest of a bed when one cell changes.
        boolean put(BlockPos pos, BlockState state) {
            if (getBlockState(pos) == state) return false;
            if (state.isAir()) blocks.remove(pos);
            else blocks.put(pos, state);
            for (var side : Direction.values()) {
                var near = pos.offset(side);
                var next = getBlockState(near);
                if (next.isAir()) continue;
                put(near, next.getStateForNeighborUpdate(side.getOpposite(), state, null, near, pos));
            }
            return true;
        }

        // Intercept the small WorldAccess surface used for a staged placement.
        int notifications;

        WorldAccess world(BlockPos reject) {
            return (WorldAccess) Proxy.newProxyInstance(Room.class.getClassLoader(),
                    new Class<?>[]{WorldAccess.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "getBlockState" -> getBlockState((BlockPos) args[0]);
                        case "setBlockState" -> {
                            var at = (BlockPos) args[0];
                            int flags = (int) args[2];
                            assertTrue((flags & Block.FORCE_STATE) != 0);
                            assertEquals(0, flags & Block.NOTIFY_NEIGHBORS);
                            if (at.equals(reject)) yield false;
                            var state = (BlockState) args[1];
                            if (state.isAir()) blocks.remove(at);
                            else blocks.put(at, state);
                            yield true;
                        }
                        case "updateNeighbors" -> {
                            notifications++;
                            yield null;
                        }
                        case "replaceWithStateForNeighborUpdate" -> {
                            var near = ((BlockPos) args[2]).toImmutable();
                            var adjacent = getBlockState(near);
                            if (!adjacent.isAir()) put(near, adjacent.getStateForNeighborUpdate((Direction) args[0],
                                    (BlockState) args[1], null, near, (BlockPos) args[3]));
                            yield null;
                        }
                        default -> throw new AssertionError(method);
                    });
        }

        void bed(BlockPos pos, BlockState state) {
            int count = notifications;
            assertTrue(BedroomItem.assemble(world(null), pos, state));
            assertEquals(count + 6, notifications);
        }
    }

    @Test
    void eachBedroomPieceRegistersWithTheCorrectWoodAndMatchingItem() {
        for (var wood : List.of("walnut", "oak", "ebony")) for (var style : List.of("modern", "georgian", "gothic")) {
            for (var name : List.of("bedside_table", "dressing_table", "four_poster_bed")) {
                var id = Identifier.of("oikos", wood + "_" + style + "_" + name);
                Block block = Registries.BLOCK.get(id);
                var piece = assertInstanceOf(BedroomFurniture.class, block);
                assertTrue(Oikos.BEDROOM.contains(piece));
                assertEquals(wood, piece.wood());
                assertEquals(style, piece.style());
                assertEquals(id.getPath(), piece.path());
                var item = assertInstanceOf(BlockItem.class, Registries.ITEM.get(id));
                assertSame(block, item.getBlock());
                assertEquals(block instanceof FourPosterBedBlock, item instanceof BedroomItem);
                for (var state : block.getStateManager().getStates()) {
                    assertEquals(BlockRenderType.MODEL, state.getRenderType());
                    for (var rotation : BlockRotation.values()) {
                        assertSame(state.with(FACING, rotation.rotate(state.get(FACING))), state.rotate(rotation));
                    }
                    for (var mirror : BlockMirror.values()) {
                        assertEquals(mirror.apply(state.get(FACING)), state.mirror(mirror).get(FACING));
                        assertSame(state, state.mirror(mirror).mirror(mirror));
                    }
                    var shape = state.getCollisionShape(new Room(), BlockPos.ORIGIN);
                    assertFalse(shape.isEmpty());
                    if (block instanceof FourPosterBedBlock bed) {
                        assertInstanceOf(BedBlock.class, block);
                        assertNull(bed.createBlockEntity(BlockPos.ORIGIN, state));
                        assertFalse(state.shouldSuffocate(new Room(), BlockPos.ORIGIN));
                        assertEquals(state.get(BEDDING), state.mirror(BlockMirror.FRONT_BACK).get(BEDDING));
                    } else {
                        assertEquals((block instanceof BedsideBlock ? 40 : 64) / 64.0, shape.getMax(Direction.Axis.Y));
                    }
                }
            }
        }
    }

    @Test
    void adjacentBedsJoinAtEitherEndWithIndependentOccupancyAndSeparateOnBreak() {
        var origin = new BlockPos(-16, 64, 15);
        for (var furniture : Oikos.BEDROOM) {
            if (!(furniture instanceof FourPosterBedBlock bed)) continue;
            for (var facing : Direction.Type.HORIZONTAL) for (var end : BedPart.values()) for (int y = 0; y < 3; ++y) {
                var room = new Room();
                var right = facing.rotateYClockwise();
                var second = origin.offset(right);
                var first = bed.placement(room, origin, facing, Direction.UP);
                room.bed(origin, first);
                var clicked = end == BedPart.HEAD ? origin.offset(facing) : origin;
                var start = clicked.offset(right);
                var next = bed.placement(room, start, right, right);
                assertEquals(end, next.get(PART));
                assertEquals(facing, next.get(FACING));
                room.bed(start, next);
                assertEquals(12, room.blocks.size());
                for (var piece : room.blocks.entrySet()) {
                    var pos = piece.getKey();
                    var state = piece.getValue();
                    assertEquals(pos.getY() - origin.getY(), state.get(SECTION));
                    var type = pos.getComponentAlongAxis(right.getAxis()) == origin.getComponentAlongAxis(right.getAxis())
                            ? Run.LEFT : Run.RIGHT;
                    assertEquals(type, run(room, pos, state));
                    // No centre post in the gap between the two sleepers.
                    if (state.get(SECTION) == 1 && state.get(PART) == BedPart.FOOT) {
                        var inside = new Vec3d(.5, .5, .5).offset(facing, -.45)
                                .offset(right, type == Run.LEFT ? .45 : -.45);
                        assertFalse(state.getOutlineShape(room, pos).getBoundingBoxes().stream()
                                .anyMatch(box -> box.contains(inside)));
                    }
                }
                var pillow = second.offset(facing);
                room.put(pillow, room.getBlockState(pillow).with(OCCUPIED, true));
                assertTrue(room.getBlockState(second).get(OCCUPIED));
                assertFalse(room.getBlockState(origin).get(OCCUPIED));
                room.put(clicked.up(y), Blocks.AIR.getDefaultState());
                assertEquals(6, room.blocks.size());
                assertTrue(room.getBlockState(pillow).get(OCCUPIED));
                room.blocks.forEach((at, s) -> assertEquals(Run.SINGLE, run(room, at, s)));
            }
        }
    }

    @Test
    void aLowCeilingStopsTheEntireBedAndAnotherFinishNeverJoins() {
        var bed = (FourPosterBedBlock) Registries.BLOCK.get(Identifier.of("oikos", "oak_modern_four_poster_bed"));
        var room = new Room();
        var pos = BlockPos.ORIGIN;
        var foot = bed.placement(room, pos, Direction.NORTH, Direction.UP);
        room.put(pos.north().up(2), Blocks.STONE.getDefaultState());
        assertFalse(extensions(pos, foot, (at, piece) -> room.getBlockState(at).isAir()));
        room.put(pos.north().up(2), Blocks.AIR.getDefaultState());
        room.bed(pos, foot);
        assertEquals(Run.LEFT, run(room, pos.west(), bed.placement(room, pos.west(), Direction.NORTH, Direction.UP)));
        for (var piece : Oikos.BEDROOM) if (piece instanceof FourPosterBedBlock other && other != bed) {
            assertEquals(Run.SINGLE, run(room, pos.west(), other.placement(room, pos.west(), Direction.NORTH, Direction.UP)));
        }
    }

    @Test
    void rejectedWritesRestoreEveryReplacedCellWithoutNotifyingNeighbours() {
        var origin = BlockPos.ORIGIN;
        for (var piece : Oikos.BEDROOM) {
            if (!(piece instanceof FourPosterBedBlock)) continue;
            var state = ((Block) piece).getDefaultState().with(FACING, Direction.NORTH);
            var reject = origin.north().up(2);
            var room = new Room();
            room.blocks.put(origin, Blocks.SHORT_GRASS.getDefaultState());
            var before = Map.copyOf(room.blocks);
            assertFalse(BedroomItem.assemble(room.world(reject), origin, state));
            assertEquals(before, room.blocks);
            assertEquals(0, room.notifications);
        }
    }

    @Test
    void longBedsShareBeddingButKeepOccupancyAcrossChunkBorders() {
        for (var piece : Oikos.BEDROOM) if (piece instanceof FourPosterBedBlock bed) {
            var room = new Room();
            var first = new BlockPos(-17, 64, 15);
            for (int i = 0; i < 36; i++) {
                var at = first.east(i);
                var foot = bed.placement(room, at, Direction.NORTH, i == 0 ? Direction.UP : Direction.EAST);
                if (i == 0) foot = foot.with(BEDDING, SilkColour.DUCK_EGG);
                assertEquals(SilkColour.DUCK_EGG, foot.get(BEDDING));
                room.bed(at, foot);
            }
            for (int i = 0; i < 36; i++) {
                var at = first.east(i).up();
                var state = room.getBlockState(at);
                var expected = i == 0 ? Run.LEFT : i == 35 ? Run.RIGHT : Run.MIDDLE;
                assertEquals(expected, run(room, at, state));
                assertEquals(expected == Run.MIDDLE, state.getCollisionShape(room, at).isEmpty());
            }
            var centre = first.east(17);
            room.put(centre, room.getBlockState(centre).with(OCCUPIED, true));
            var canopy = centre.north().up(2);
            var chosen = room.getBlockState(canopy).with(BEDDING, SilkColour.IVORY);
            var original = Map.copyOf(room.blocks);
            assertFalse(dress(room.world(null), canopy, chosen, at -> !at.equals(first)));
            assertEquals(original, room.blocks);
            assertFalse(dress(room.world(first), canopy, chosen, at -> true));
            assertEquals(original, room.blocks);
            assertTrue(dress(room.world(null), canopy, chosen, at -> true));
            assertTrue(room.getBlockState(centre).get(OCCUPIED));
            assertTrue(room.getBlockState(centre.north()).get(OCCUPIED));
            room.blocks.forEach((p,s) -> assertEquals(SilkColour.IVORY, s.get(BEDDING)));
            room.put(centre, Blocks.AIR.getDefaultState());
            assertEquals(35 * 6, room.blocks.size());
            assertTrue(dress(room.world(null), first, room.getBlockState(first).with(BEDDING, SilkColour.BURGUNDY), at -> true));
            room.blocks.forEach((p,s) -> assertEquals(p.getX() < 0 ? SilkColour.BURGUNDY : SilkColour.IVORY, s.get(BEDDING)));
            assertEquals(Run.RIGHT, run(room, centre.west(), room.getBlockState(centre.west())));
            assertEquals(Run.LEFT, run(room, centre.east(), room.getBlockState(centre.east())));
        }
    }

    @Test
    void bedsideAndDressingTablesConnectWithoutPairingOrCascading() {
        for (var piece : Oikos.BEDROOM) {
            if (!(piece instanceof BedsideBlock || piece instanceof DressingTableBlock)) continue;
            for (var front : Direction.Type.HORIZONTAL) {
                var side = front.rotateYCounterclockwise();
                var origin = new BlockPos(-16, 64, 15);
                var state = ((Block) piece).getDefaultState().with(FACING, front);
                var room = new Room();
                room.put(origin, state);
                assertEquals(Run.SINGLE, run(room, origin, state));
                for (int i = 1; i < 48; i++) room.put(origin.offset(side, i), state);
                for (int i = 0; i < 48; i++) {
                    var at = origin.offset(side, i);
                    assertEquals(i == 0 ? Run.LEFT : i == 47 ? Run.RIGHT : Run.MIDDLE, run(room, at, state));
                    var shape = state.getCollisionShape(room, at);
                    if (i > 0 && i < 47) {
                        assertEquals(0, shape.getMin(side.getAxis()));
                        assertEquals(1, shape.getMax(side.getAxis()));
                    }
                }
                var gap = origin.offset(side, 21);
                room.put(gap, Blocks.AIR.getDefaultState());
                assertEquals(47, room.blocks.size());
                room.put(gap, state.with(FACING, front.getOpposite()));
                assertEquals(Run.RIGHT, run(room, gap.offset(side.getOpposite()), state));
                assertEquals(Run.LEFT, run(room, gap.offset(side), state));
            }
        }
    }

    @Test
    void everyDressingTableTopAcceptsDeskAndTableLampsAtExactlyOneMetre() {
        var pos = new BlockPos(15, 70, -16);
        var above = pos.up();
        for (var piece : Oikos.BEDROOM) {
            if (!(piece instanceof DressingTableBlock table)) continue;
            for (var front : Direction.Type.HORIZONTAL) for (var run : Run.values()) {
                var room = new Room();
                var world = room.world(null);
                var desk = table.getDefaultState().with(FACING, front);
                room.put(pos, desk);
                var side = front.rotateYClockwise();
                if (run == Run.RIGHT || run == Run.MIDDLE) room.put(pos.offset(side), desk);
                if (run == Run.LEFT || run == Run.MIDDLE) room.put(pos.offset(side.getOpposite()), desk);
                var surface = Vec3d.ofBottomCenter(above);
                var eye = surface.offset(front, 1.1).add(0, .62, 0);
                var hit = desk.getOutlineShape(room, pos).raycast(eye, surface.add(0, -.01, 0), pos);
                assertNotNull(hit);
                assertEquals(Direction.UP, hit.getSide());
                assertEquals(above, hit.getBlockPos().offset(hit.getSide()));
                assertEquals(surface.y, hit.getPos().y, 1e-6);
                assertEquals(1, desk.getCollisionShape(room, pos).getMax(Direction.Axis.Y));
                for (var lamp : Oikos.LIGHTS) {
                    if (!lamp.deskMounted()) continue;
                    var state = lamp.getDefaultState().with(FACING, front);
                    assertTrue(state.canPlaceAt(world, above), state::toString);
                    room.put(above, state);
                    assertEquals(0, state.getOutlineShape(room, above).getMin(Direction.Axis.Y));
                    assertEquals(surface.y + lamp.fixture().sourceY / 64,
                            PictureLightBlock.source(room, above, state).y, 1e-6);
                    room.put(pos, Blocks.AIR.getDefaultState());
                    assertTrue(room.getBlockState(above).isAir());
                    room.put(pos, desk);
                }
            }
        }
    }

    @Test
    void everyChairCentresAndClearsTheEntireDressingTableThroughoutItsSlide() {
        var pos = BlockPos.ORIGIN;
        for (var furniture : Oikos.BEDROOM) {
            if (!(furniture instanceof DressingTableBlock table)) continue;
            for (var front : Direction.Type.HORIZONTAL) for (var run : Run.values()) {
                var room = new Room();
                var desk = table.getDefaultState().with(FACING, front);
                room.put(pos, desk);
                if (run == Run.RIGHT || run == Run.MIDDLE) room.put(pos.offset(front.rotateYClockwise()), desk);
                if (run == Run.LEFT || run == Run.MIDDLE) room.put(pos.offset(front.rotateYCounterclockwise()), desk);
                assertEquals(run, run(room, pos, desk));
                var side = run == Run.RIGHT ? front.rotateYClockwise() : front.rotateYCounterclockwise();
                var base = pos.offset(front);
                for (var chair : Oikos.CHAIRS) {
                    var seat = chair.placement(room, base, side, front);
                    var upper = seat.with(ChairBlock.HALF, DoubleBlockHalf.UPPER);
                    assertEquals(front.getOpposite(), seat.get(FACING));
                    assertTrue(ChairBlock.canTuck(room, base, seat));
                    float offset = run == Run.LEFT ? .5f : run == Run.RIGHT ? -.5f : 0;
                    assertEquals(offset, ChairBlock.lateral(room, base, seat));
                    assertEquals(offset, ChairBlock.lateral(room, base.up(), upper));
                    float slide = ChairBlock.travel(seat.cycle(ChairBlock.TUCKED));
                    for (var box : seat.getCollisionShape(room, base).getBoundingBoxes()) {
                        var sweep = box.offset(base).stretch(-front.getOffsetX() * slide, 0, -front.getOffsetZ() * slide);
                        for (var at : room.blocks.keySet()) {
                            var tableShape = room.getBlockState(at).getCollisionShape(room, at);
                            assertFalse(tableShape.getBoundingBoxes().stream().anyMatch(b -> sweep.intersects(b.offset(at))),
                                    () -> chair.path() + " overlaps " + table.path() + " at " + run);
                        }
                    }
                    room.put(base.offset(side).up(), Blocks.STONE.getDefaultState());
                    assertEquals(offset == 0, ChairBlock.canTuck(room, base, seat));
                    assertEquals(0, ChairBlock.lateral(room, base.up(), upper));
                    room.put(base.offset(side).up(), Blocks.AIR.getDefaultState());
                }
            }
        }
    }
}
