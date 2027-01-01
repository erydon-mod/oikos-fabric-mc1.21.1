package com.oliver.oikos;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.EntityShapeContext;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import net.minecraft.world.EmptyBlockView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.oliver.oikos.PanellingBlock.*;
import static com.oliver.oikos.PanellingBlock.Part.*;
import static org.junit.jupiter.api.Assertions.*;

class PanellingBlockTest {
    private static final BlockPos BASE = new BlockPos(12, 78, -3);

    @BeforeAll
    static void register() {
        BookshelfBlockTest.registerFurniture();
    }

    private static PanellingBlock panel(String wood, String style) {
        var id = Identifier.of("oikos", wood + "_" + style + "_panelling");
        return assertInstanceOf(PanellingBlock.class, Registries.BLOCK.get(id));
    }

    @Test
    void selectionAndCollisionGrowFromTheBackWallInEighths() {
        assertEquals(9, Oikos.PANELLING.size());
        for (String wood : List.of("walnut", "oak", "ebony")) {
            for (String style : List.of("modern", "gothic", "georgian")) {
                var panel = panel(wood, style);
                assertTrue(Oikos.PANELLING.contains(panel));
                assertEquals(wood, panel.wood());
                assertEquals(style, panel.style());
                assertSame(panel, assertInstanceOf(BlockItem.class, panel.asItem()).getBlock());
                boolean carved = !style.equals("modern");
                assertEquals(carved, inlay(panel.getDefaultState()));
                assertEquals(1, panel.getDefaultState().get(LAYERS).intValue());
                assertEquals((carved ? 2 : 1) * 4 * 8 * 2 * 29, panel.getStateManager().getStates().size());
                for (var state : panel.getStateManager().getStates()) {
                    if (!singleWall(state)) continue;
                    var front = state.get(FACING);
                    double depth = state.get(LAYERS) / 8.0;
                    var expected = List.of(switch (front) {
                        case NORTH -> new Box(0, 0, 1 - depth, 1, 1, 1);
                        case SOUTH -> new Box(0, 0, 0, 1, 1, depth);
                        case WEST -> new Box(1 - depth, 0, 0, 1, 1, 1);
                        case EAST -> new Box(0, 0, 0, depth, 1, 1);
                        default -> throw new AssertionError(front);
                    });
                    assertEquals(expected, state.getOutlineShape(EmptyBlockView.INSTANCE, BASE).getBoundingBoxes());
                    assertEquals(expected, state.getCollisionShape(EmptyBlockView.INSTANCE, BASE).getBoundingBoxes());
                    assertFalse(state.hasBlockEntity());
                    assertEquals(carved, state.contains(INLAY));
                    for (var rotation : BlockRotation.values()) {
                        assertSame(state.with(FACING, rotation.rotate(front)), state.rotate(rotation));
                    }
                    for (var mirror : BlockMirror.values()) {
                        assertSame(state.with(FACING, mirror.apply(front)), state.mirror(mirror));
                    }
                }
            }
        }
    }

    @Test
    void touchingBoundariesSelectTheSupportAndPostHitsChooseTheClickedSide() {
        var panel = panel("oak", "georgian");
        var wall = new Wall();
        for (var side : Direction.values()) {
            var hit = Vec3d.ofCenter(BASE).offset(side, -.5);
            var corner = Vec3d.of(BASE).add(side.getOffsetX() < 0 ? 1 : 0,
                    side.getOffsetY() < 0 ? 1 : 0, side.getOffsetZ() < 0 ? 1 : 0);
            for (var boundary : List.of(hit, corner, hit.offset(side, .0001))) {
                var face = requestedFace(BASE, side, boundary);
                assertEquals(side.getOpposite(), face);
                var placed = panel.placement(wall, BASE, face, Direction.NORTH, ItemStack.EMPTY);
                assertEquals(bit(face), faceMask(placed));
                assertEquals(1, placed.get(LAYERS));
                assertSame(SINGLE, storedPart(placed));
            }
            var post = Vec3d.ofCenter(BASE).offset(side, side.getAxis().isVertical() ? .5 : .125);
            assertEquals(side, requestedFace(BASE, side, post));
        }
    }

    @Test
    void centreTargetSelectsAllSixFacesWithoutObstructingTheGap() {
        var panel = panel("oak", "gothic");
        var stack = new ItemStack(panel);
        var building = new EntityShapeContext(false, 0, stack, fluid -> false, null) {};
        var other = new EntityShapeContext(false, 0, new ItemStack(panel("oak", "modern")), fluid -> false, null) {};
        var centre = Vec3d.ofCenter(BASE);
        for (var side : Direction.values()) {
            var wall = side.getAxis() == Direction.Axis.Z ? Direction.WEST : Direction.NORTH;
            var state = withFaces(panel.getDefaultState(), bit(wall));
            var eye = centre.offset(side, 1.5);
            var target = state.getOutlineShape(EmptyBlockView.INSTANCE, BASE, building);
            var hit = target.raycast(eye, centre, BASE);
            assertNotNull(hit);
            assertEquals(side, hit.getSide());
            var face = requestedFace(BASE, hit.getSide(), hit.getPos());
            assertEquals(bit(side) | bit(wall), faceMask(edit(state, face, stack, true, false)));
            assertNull(state.getOutlineShape(EmptyBlockView.INSTANCE, BASE, other).raycast(eye, centre, BASE));
            assertNull(state.getCollisionShape(EmptyBlockView.INSTANCE, BASE, building).raycast(eye, centre, BASE));
        }
    }

    @Test
    void allFaceMasksRotateMirrorAndCollideOnlyWithTheOccupiedEighths() {
        var panel = panel("oak", "gothic");
        for (int mask = 1; mask <= 63; mask++) for (int depth = 1; depth <= 8; depth++) {
            var state = withFaces(panel.getDefaultState().with(LAYERS, depth), mask);
            assertEquals(mask, faceMask(state));
            var shape = state.getCollisionShape(EmptyBlockView.INSTANCE, BASE);
            assertSame(shape, state.getOutlineShape(EmptyBlockView.INSTANCE, BASE));
            for (var turn : BlockRotation.values()) {
                int expected = 0;
                for (var side : Direction.values()) if ((mask & bit(side)) != 0) expected |= bit(turn.rotate(side));
                assertEquals(expected, faceMask(state.rotate(turn)));
            }
            for (var mirror : BlockMirror.values()) {
                int expected = 0;
                for (var side : Direction.values()) if ((mask & bit(side)) != 0) expected |= bit(mirror.apply(side));
                assertEquals(expected, faceMask(state.mirror(mirror)));
                assertSame(state, state.mirror(mirror).mirror(mirror));
            }
            var boxes = shape.getBoundingBoxes();
            for (int x=0; x<8; x++) for (int y=0; y<8; y++) for (int z=0; z<8; z++) {
                boolean inside = covers(state,Direction.WEST) && x < depth || covers(state,Direction.EAST) && x >= 8-depth
                        || covers(state,Direction.DOWN) && y < depth || covers(state,Direction.UP) && y >= 8-depth
                        || covers(state,Direction.NORTH) && z < depth || covers(state,Direction.SOUTH) && z >= 8-depth;
                boolean solid = false;
                for (var box : boxes) solid |= box.contains((x+.5)/8, (y+.5)/8, (z+.5)/8);
                assertEquals(inside,solid);
            }
        }
    }

    @Test
    void matchingClicksAddMissingFacesAndOnlyDirectSneakThickens() {
        var panel = panel("oak", "georgian");
        var stack = new ItemStack(panel);
        var otherWood = new ItemStack(panel("walnut", "georgian"));
        var otherStyle = new ItemStack(panel("oak", "gothic"));
        for (int mask = 1; mask <= 63; mask++) for (int depth = 1; depth <= 8; depth++) {
            var state = withFaces(panel.getDefaultState().with(LAYERS, depth).with(INLAY, false).with(WATERLOGGED,true), mask);
            for (var side : Direction.values()) {
                assertNull(edit(state,side,stack,false,true));
                assertNull(edit(state,side,otherWood,true,true));
                assertNull(edit(state,side,otherStyle,true,false));
                var thick = edit(state,side,stack,true,true);
                if (depth == 8) assertNull(thick);
                else assertSame(state.with(LAYERS,depth+1),thick);
                var next = edit(state,side,stack,true,false);
                if (covers(state,side)) assertNull(next);
                else {
                    assertEquals(mask | bit(side), faceMask(next));
                    assertEquals(depth, next.get(LAYERS));
                    assertTrue(next.get(WATERLOGGED));
                    assertFalse(inlay(next));
                    assertSame(next, edit(state,side,stack,false,false));
                }
            }
        }
    }

    @Test
    void copiedCornersApplyOnlyToFreshCellsAndWaterComesFromTheDestination() {
        var panel = panel("oak","gothic");
        var wall = new Wall();
        var corner = withFaces(panel.getDefaultState().with(INLAY,false).with(LAYERS,3), 1|8);
        var copy = copyPanel(corner);
        wall.blocks.put(BASE, Blocks.WATER.getDefaultState());
        var placed = panel.placement(wall, BASE, Direction.EAST, Direction.NORTH, copy);
        assertEquals(faceMask(corner), faceMask(placed));
        assertTrue(placed.get(WATERLOGGED));
        // This fixture registers Oikos after vanilla has populated its state caches.
        placed.initShapeCache();
        assertFalse(placed.getFluidState().isEmpty());
        assertEquals(3, placed.get(LAYERS));
        assertFalse(inlay(placed));
        var target = panel.getDefaultState();
        assertSame(target.with(LAYERS,2), edit(target,Direction.EAST,copy,true,true));
        var extra = edit(target,Direction.EAST,copy,true,false);
        assertEquals(2|4, faceMask(extra));
        assertEquals(1, extra.get(LAYERS));
        assertTrue(inlay(extra));
    }

    @Test
    void wallsInTheSameCornerHaveIndependentHeightsAndRespectCaps() {
        var wall = new Wall();
        var single = panel("oak","gothic").getDefaultState();
        var corner = withFaces(single, 2|4);
        wall.blocks.put(BASE, corner);
        wall.blocks.put(BASE.up(), single);
        wall.blocks.put(BASE.up(2), single.with(INLAY,false));
        assertEquals(DADO,profile(wall,BASE,corner,Direction.SOUTH));
        assertEquals(SINGLE,profile(wall,BASE,corner,Direction.EAST));
        assertEquals(MIDDLE,profile(wall,BASE.up(),single,Direction.SOUTH));
        assertEquals(CROWN,profile(wall,BASE.up(2),single,Direction.SOUTH));
        assertFalse(inlay(wall,BASE.up(),single,Direction.SOUTH));
        var cap = withFaces(corner,2|4|16);
        assertEquals(SINGLE,profile(wall,BASE,cap,Direction.SOUTH));
        assertEquals(SINGLE,profile(wall,BASE,cap,Direction.UP));
    }

    @Test
    void thickeningAnInteriorPanelSplitsTheRunUntilItsNeighboursCatchUp() {
        var panel = panel("oak", "georgian");
        var wall = new Wall();
        wall.blocks.put(BASE, panel.getDefaultState().with(INLAY, false));
        for (int y = 1; y < 5; ++y) wall.place(y, panel, true);
        wall.expect(31);
        var stack = new ItemStack(panel);
        for (int y : List.of(2, 1, 3, 0, 4)) {
            var next = edit(wall.at(y), Direction.NORTH, stack, true, true);
            assertNotNull(next);
            wall.blocks.put(BASE.up(y), join(next, wall.at(y - 1), wall.at(y + 1)));
            wall.update(BASE.up(y), true);
            if (y == 2) {
                assertEquals(BOTTOM, storedPart(wall.at(0)));
                assertEquals(TOP, storedPart(wall.at(1)));
                assertEquals(SINGLE, storedPart(wall.at(2)));
                assertEquals(BOTTOM, storedPart(wall.at(3)));
                assertEquals(TOP, storedPart(wall.at(4)));
            }
        }
        wall.expect(31);
        for (int y = 0; y < 5; ++y) {
            assertEquals(2, wall.at(y).get(LAYERS).intValue());
            assertFalse(inlay(wall.at(y)));
        }
    }

    @Test
    void everyInsertionAndRemovalInASevenCellRunConvergesInEitherUpdateOrder() {
        var panel = panel("oak", "modern");
        for (boolean upwards : List.of(true, false)) {
            for (int mask = 0; mask < 128; mask++) {
                var wall = new Wall();
                for (int i = 0; i < 7; ++i) {
                    int y = upwards ? i : 6 - i;
                    if ((mask & (1 << y)) != 0) wall.place(y, panel, upwards);
                }
                wall.expect(mask);
                for (int y = 0; y < 7; ++y) {
                    boolean filled = (mask & (1 << y)) != 0;
                    if (filled) wall.remove(y, upwards);
                    else wall.place(y, panel, upwards);
                    wall.expect(mask ^ (1 << y));
                    if (filled) wall.place(y, panel, upwards);
                    else wall.remove(y, upwards);
                    wall.expect(mask);
                }
            }
        }
    }

    @Test
    void woodStyleFacingAndThicknessAllBreakTheVerticalRun() {
        var panel = panel("oak", "georgian");
        var state = panel.getDefaultState();
        for (var other : List.of(panel("walnut", "georgian").getDefaultState(),
                panel("oak", "gothic").getDefaultState(), state.with(FACING, Direction.SOUTH), state.with(LAYERS, 2))) {
            assertSame(state, join(state, other, other));
            var wall = new Wall();
            wall.blocks.put(BASE.up(), withPart(other, TOP));
            assertNull(partner(wall, BASE, withPart(state, BOTTOM)));
        }
    }

    @Test
    void oppositeAnchorsJoinOnlyAtFullDepthAndOnTheSameAxis() {
        var panel = panel("oak", "georgian");
        for (var front : Direction.Type.HORIZONTAL) {
            for (int depth = 1; depth <= 8; depth++) {
                var lower = panel.getDefaultState().with(FACING, front).with(LAYERS, depth);
                var upper = lower.with(FACING, front.getOpposite()).with(INLAY, false);
                assertEquals(depth == 8, matches(lower, upper));
                assertFalse(matches(lower, upper.with(FACING, front.rotateYClockwise())));
                var wall = new Wall();
                wall.blocks.put(BASE, lower);
                wall.blocks.put(BASE.up(), join(upper, lower, wall.at(2)));
                wall.update(BASE.up(), false);
                assertEquals(depth == 8 ? BOTTOM : SINGLE, storedPart(wall.at(0)));
                assertEquals(depth == 8 ? TOP : SINGLE, storedPart(wall.at(1)));
                assertEquals(depth == 8 ? BASE.up() : null, partner(wall, BASE, wall.at(0)));
                assertEquals(depth != 8, inlay(wall.at(0)));
                // Turning a full panel across the run should split the arch again.
                var turned = wall.at(1).with(FACING, front.rotateYClockwise());
                wall.blocks.put(BASE.up(), join(turned, wall.at(0), wall.at(2)));
                wall.update(BASE.up(), false);
                assertEquals(SINGLE, storedPart(wall.at(0)));
                assertEquals(SINGLE, storedPart(wall.at(1)));
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"georgian", "gothic"})
    void onlyTheTwoPartsOfThisArchShareInlay(String style) {
        var panel = panel("walnut", style);
        var wall = new Wall();
        wall.blocks.put(BASE, panel.getDefaultState().with(INLAY, false));
        wall.blocks.put(BASE.east(), panel.getDefaultState());
        assertNull(partner(wall, BASE, wall.at(0)));
        for (int height = 2; height <= 6; height++) {
            wall.place(height - 1, panel, true);
            int foot = height - 2, head = height - 1;
            assertEquals(BASE.up(head), partner(wall, BASE.up(foot), wall.at(foot)));
            assertEquals(BASE.up(foot), partner(wall, BASE.up(head), wall.at(head)));
            for (int y = 0; y < foot; ++y) assertNull(partner(wall, BASE.up(y), wall.at(y)));
            assertFalse(inlay(wall.at(foot)));
            assertFalse(inlay(wall.at(head)));
        }
        // Inserting a new foot under an existing single also retains its inlay.
        var other = new Wall();
        other.blocks.put(BASE.up(), panel.getDefaultState().with(INLAY, false));
        other.place(0, panel, false);
        assertFalse(inlay(other.at(0)));
        assertFalse(inlay(other.at(1)));
    }

    @Test
    void carvedFacesToggleWithOtherItemsButKeepTheMatchingPanelForLayering() {
        var empty = ItemStack.EMPTY;
        var stick = new ItemStack(Items.DEBUG_STICK);
        for (var panel : Oikos.PANELLING) {
            for (var state : panel.getStateManager().getStates()) {
                for (var face : Direction.values()) {
                    var part = storedPart(state);
                    boolean target = state.contains(INLAY) && (covers(state, face) || covers(state, face.getOpposite()))
                            && (panel.style().equals("gothic") || part != DADO && part != EXTRA);
                    assertEquals(target, canToggle(state, face, true, empty, empty));
                    assertEquals(target, canToggle(state, face, false, empty, empty));
                    assertEquals(target, canToggle(state, face, false, new ItemStack(Items.STONE), empty));
                    assertFalse(canToggle(state, face, false, new ItemStack(panel), empty));
                    assertFalse(canToggle(state, face, false, new ItemStack(Items.WATER_BUCKET), empty));
                    assertFalse(canToggle(state, face, true, new ItemStack(Items.STONE), empty));
                    assertFalse(canToggle(state, face, true, stick, empty));
                    assertFalse(canToggle(state, face, true, empty, stick));
                }
            }
        }
    }

    private static final class Wall implements BlockView {
        private final Map<BlockPos, BlockState> blocks = new HashMap<>();

        BlockState at(int y) {
            return getBlockState(BASE.up(y));
        }

        void place(int y, PanellingBlock panel, boolean upwards) {
            var pos = BASE.up(y);
            blocks.put(pos, panel.placement(this, pos, Direction.SOUTH, Direction.SOUTH, ItemStack.EMPTY));
            update(pos, upwards);
        }

        void remove(int y, boolean upwards) {
            var pos = BASE.up(y);
            blocks.remove(pos);
            update(pos, upwards);
        }

        // Only changed neighbours can propagate another update. A full sweep
        // would mask stale parts left behind after a split or insertion.
        private void update(BlockPos pos, boolean upwards) {
            var queue = new ArrayDeque<BlockPos>();
            queue.add(pos);
            int updates = 0;
            while (!queue.isEmpty()) {
                assertTrue(++updates < 32, "Panel updates did not converge");
                var changed = queue.remove();
                var first = upwards ? Direction.UP : Direction.DOWN;
                for (var side : List.of(first, first.getOpposite())) {
                    var p = changed.offset(side);
                    var old = getBlockState(p);
                    if (!(old.getBlock() instanceof PanellingBlock)) continue;
                    var next = join(old, getBlockState(p.down()), getBlockState(p.up()));
                    if (old != next) {
                        blocks.put(p, next);
                        queue.add(p);
                    }
                }
            }
        }

        void expect(int mask) {
            for (int y = 0; y < 7; ++y) {
                if ((mask & (1 << y)) == 0) {
                    assertTrue(at(y).isAir());
                    continue;
                }
                int bottom = y, top = y;
                while (bottom > 0 && (mask & (1 << (bottom - 1))) != 0) bottom--;
                while ((mask & (1 << (top + 1))) != 0) top++;
                Part expected;
                if (top == bottom) expected = SINGLE;
                else if (top == bottom + 1) expected = y == bottom ? BOTTOM : TOP;
                else if (y == bottom) expected = DADO;
                else if (y == top) expected = CROWN;
                else expected = y == top - 1 ? MIDDLE : EXTRA;
                assertEquals(expected, storedPart(at(y)));
            }
        }

        public int getBottomY() { return -64; }
        public int getHeight() { return 384; }
        public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.getDefaultState()); }
    }
}
