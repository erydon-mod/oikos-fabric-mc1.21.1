package com.oliver.oikos;

import com.oliver.oikos.client.DoorTargeting;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.Registries;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.oliver.oikos.BookshelfDoorBlock.*;
import static net.minecraft.block.HorizontalFacingBlock.FACING;
import static net.minecraft.state.property.Properties.OPEN;
import static org.junit.jupiter.api.Assertions.*;

class BookshelfDoorBlockTest {
    private static final BlockPos ORIGIN = new BlockPos(-16, 64, 15);
    private static BlockState oak, walnut, ordinary;

    @BeforeAll
    static void registeredDoors() {
        BookshelfBlockTest.registerFurniture();
        oak = state("oak_leather_bookshelf_door");
        walnut = state("walnut_leather_bookshelf_door");
        ordinary = state("oak_leather_bookshelf");
    }

    private static BlockState state(String path) {
        return Registries.BLOCK.get(Identifier.of("oikos", path)).getDefaultState();
    }

    @Test
    void openAndCloseAnIrregularPanelAcrossSignedChunkEdgesWithoutMovingAdjacentShelves() {
        for (Direction front : Direction.Type.HORIZONTAL) {
            var side = front.rotateYClockwise();
            var closed = oak.with(FACING, front);
            var reversed = closed.with(FACING, front.getOpposite());
            var wall = new Wall();
            // A hollow rectangle with a projecting cell. Alternate the placement direction.
            for (int x = -2; x <= 2; x++) {
                for (int y = 0; y < 4; y++) {
                    if (Math.abs(x) == 2 || y == 0 || y == 3) {
                        wall.blocks.put(ORIGIN.offset(side, x).up(y), ((x + y) & 1) == 0 ? closed : reversed);
                    }
                }
            }
            BlockPos tip = ORIGIN.offset(side, 3).up(2);
            wall.blocks.put(tip, reversed);
            // Lowest Y wins, then lowest Z or X along that row, even with an overhang.
            var low = front.getAxis() == Direction.Axis.Z ? Direction.WEST : Direction.NORTH;
            var anchor = ORIGIN.offset(low, 2);
            wall.blocks.put(anchor, reversed);
            wall.blocks.put(anchor.up().offset(low), closed);
            var panel = Map.copyOf(wall.blocks);
            wall.blocks.put(ORIGIN.up(), ordinary.with(FACING, front));
            wall.blocks.put(ORIGIN.down(), walnut.with(FACING, front));
            wall.blocks.put(ORIGIN.up(4), closed.with(FACING, side));
            wall.blocks.put(ORIGIN.offset(front), closed);
            wall.blocks.put(ORIGIN.offset(front.getOpposite()), reversed);
            wall.blocks.put(ORIGIN.offset(side, 4).up(3), closed); // Diagonal contact only.
            assertFalse(togglePanel(wall, ORIGIN.up()));
            var swing = reversed.get(FACING);
            for (var clicked : List.of(ORIGIN, tip)) {
                var before = Map.copyOf(wall.blocks);
                assertTrue(togglePanel(wall, clicked));
                before.forEach((pos, state) -> {
                    var actual = wall.state(pos);
                    if (panel.containsKey(pos)) {
                        assertSame(state.with(OPEN, true).with(SWING_BACK, state.get(FACING) != swing), actual);
                        assertEquals(swing, openingSide(actual));
                    } else {
                        assertSame(state, actual, pos::toString);
                    }
                });
                assertTrue(togglePanel(wall, anchor));
                before.forEach((pos, state) -> assertSame(panel.containsKey(pos) ? reversed : state, wall.state(pos)));
            }
            assertEquals(4 * panel.size(), wall.writes);
        }
    }

    @Test
    void placementInheritsOnlyMatchingDoorFacingsInDownUpLeftRightOrder() {
        for (Direction front : Direction.Type.HORIZONTAL) {
            var placed = oak.with(FACING, front);
            var reversed = placed.with(FACING, front.getOpposite());
            var left = ORIGIN.offset(front.rotateYClockwise());
            var right = ORIGIN.offset(front.rotateYCounterclockwise());
            var wall = new Wall();
            wall.blocks.put(ORIGIN.down(), ordinary.with(FACING, front.getOpposite()));
            wall.blocks.put(ORIGIN.up(), walnut.with(FACING, front.getOpposite()));
            wall.blocks.put(left, oak.with(FACING, front.rotateYClockwise()));
            wall.blocks.put(ORIGIN.offset(front), reversed);
            assertSame(placed, alignPlacement(placed, wall, ORIGIN, Direction.NORTH));

            // Add neighbours in reverse priority. An open door passes on the physical swing side.
            wall.blocks.put(right, reversed.with(OPEN, true).with(SWING_BACK, true));
            assertSame(placed, alignPlacement(placed, wall, ORIGIN, Direction.NORTH));
            wall.blocks.put(right, reversed.with(OPEN, true));
            assertSame(reversed, alignPlacement(placed, wall, ORIGIN, Direction.NORTH));
            wall.blocks.put(left, placed);
            assertSame(placed, alignPlacement(placed, wall, ORIGIN, Direction.NORTH));
            wall.blocks.put(ORIGIN.up(), reversed);
            assertSame(reversed, alignPlacement(placed, wall, ORIGIN, Direction.NORTH));
            wall.blocks.put(ORIGIN.down(), placed);
            assertSame(placed, alignPlacement(placed, wall, ORIGIN, Direction.NORTH));
        }
    }

    @Test
    void topAndUndersidePassUseAndStackOnTheClickedDoorEvenFromTheSide() {
        for (Direction face : List.of(Direction.UP, Direction.DOWN)) {
            for (Direction front : Direction.Type.HORIZONTAL) {
                for (boolean open : List.of(false, true)) {
                    var wall = new Wall();
                    var door = oak.with(FACING, front).with(OPEN, open).with(SWING_BACK, open);
                    var target = ORIGIN.offset(face);
                    var placed = oak.with(FACING, front.rotateYClockwise());
                    wall.blocks.put(ORIGIN, door);
                    wall.blocks.put(target.offset(face), placed);
                    var at = Vec3d.ofCenter(ORIGIN).offset(face, .5).offset(openingSide(door), .48);
                    var hit = new BlockHitResult(at, face, ORIGIN, false);
                    assertEquals(ActionResult.PASS, door.onUse(null, null, hit));
                    assertSame(oak.with(FACING, openingSide(door)), alignPlacement(placed, wall, target, face));
                    wall.blocks.put(ORIGIN, walnut.with(FACING, front));
                    assertSame(placed, alignPlacement(placed, wall, target, face));
                }
            }
        }
    }

    @Test
    void differentBindingsInTheSameWoodKeepIndependentFacingsFramesAndPanels() {
        for (String wood : List.of("walnut", "oak", "ebony")) {
            var leather = state(wood + "_leather_bookshelf_door").with(FACING, Direction.NORTH);
            var tawed = state(wood + "_alum_tawed_bookshelf_door").with(FACING, Direction.SOUTH);
            var wall = new Wall();
            var beside = ORIGIN.east();
            wall.blocks.put(ORIGIN, leather);
            assertSame(tawed, alignPlacement(tawed, wall, beside, Direction.NORTH));
            wall.blocks.put(beside, tawed);
            assertSame(leather, alignPlacement(leather, wall, ORIGIN, Direction.NORTH));
            assertSame(tawed, alignPlacement(tawed.with(FACING, Direction.NORTH), wall, beside.up(), Direction.NORTH));
            assertFalse(samePanel(leather, tawed));

            assertTrue(togglePanel(wall, beside));
            assertSame(leather, wall.state(ORIGIN));
            assertTrue(togglePanel(wall, ORIGIN));
            assertSame(tawed.with(OPEN, true), wall.state(beside));
            for (var pos : List.of(ORIGIN, beside)) {
                assertEquals(LEFT | RIGHT | TOP | BOTTOM, frameMask(wall.state(pos), wall, pos));
            }
            assertTrue(togglePanel(wall, beside));
            assertSame(leather.with(OPEN, true), wall.state(ORIGIN));
            assertSame(tawed, wall.state(beside));
        }
    }

    @Test
    void mixedOpenStatesFollowWhicheverDoorWasClicked() {
        var wall = new Wall();
        var closed = walnut.with(FACING, Direction.EAST);
        var open = walnut.with(FACING, Direction.WEST).with(OPEN, true);
        assertTrue(samePanel(open, closed));
        assertFalse(samePanel(open, ordinary));
        assertFalse(samePanel(open, oak.with(FACING, Direction.EAST)));
        for (boolean opening : List.of(true, false)) {
            wall.blocks.put(ORIGIN, closed);
            wall.blocks.put(ORIGIN.up(), open);
            assertTrue(togglePanel(wall, opening ? ORIGIN : ORIGIN.up()));
            assertSame(closed.with(OPEN, opening), wall.state(ORIGIN));
            assertSame(opening ? open.with(SWING_BACK, true) : closed, wall.state(ORIGIN.up()));
        }
    }

    @Test
    void largePanelHasNoSmallSizeOrRecursionLimitAndStopsAtWorldHeight() {
        var wall = new Wall();
        var door = oak.with(FACING, Direction.NORTH);
        for (int x = -128; x <= 128; x++) {
            for (int y = -64; y <= -32; y++) wall.blocks.put(new BlockPos(x, y, 16), door);
        }
        assertTrue(togglePanel(wall, new BlockPos(128, -64, 16)));
        assertTrue(wall.blocks.values().stream().allMatch(BookshelfDoorBlock::isOpen));
        assertTrue(togglePanel(wall, new BlockPos(-128, -32, 16)));
        assertTrue(wall.blocks.values().stream().allMatch(s -> s == door));
        assertEquals(2 * 257 * 33, wall.writes);
        var highest = new BlockPos(0, 319, 0);
        wall.blocks.put(highest, door);
        assertTrue(togglePanel(wall, highest));
    }

    @Test
    void toggleNeedsLoadedAndPermittedCellsAndCannotCloseOnAnOccupant() {
        var wall = new Wall();
        var door = oak.with(FACING, Direction.NORTH);
        var end = ORIGIN.east(4);
        for (int i = 0; i <= 4; i++) wall.blocks.put(ORIGIN.east(i),
                i % 2 == 0 ? door : door.with(FACING, Direction.SOUTH));
        var before = Map.copyOf(wall.blocks);
        wall.unloaded = ORIGIN.west();
        assertFalse(togglePanel(wall, end));
        wall.unloaded = null;
        wall.denied = end;
        assertFalse(togglePanel(wall, ORIGIN));
        assertEquals(0, wall.writes);
        assertEquals(before, wall.blocks);

        wall.denied = null;
        wall.occupant = new Box(end);
        assertTrue(togglePanel(wall, ORIGIN.east()));
        var opened = Map.copyOf(wall.blocks);
        assertTrue(opened.values().stream().allMatch(s -> isOpen(s) && openingSide(s) == Direction.NORTH));
        assertFalse(togglePanel(wall, ORIGIN));
        assertEquals(opened, wall.blocks);
        assertEquals(5, wall.writes);
        wall.occupant = null;
        wall.failWrite = end;
        assertFalse(togglePanel(wall, ORIGIN));
        assertEquals(opened, wall.blocks, "a failed write must roll the other cells back");
        wall.failWrite = null;
        assertTrue(togglePanel(wall, end));
        before.keySet().forEach(pos -> assertSame(door, wall.state(pos)));
        // A failure half-way through opening must also restore any pre-existing mixed swing.
        wall.blocks.put(ORIGIN.east(), door.with(FACING, Direction.SOUTH).with(OPEN, true));
        var mixed = Map.copyOf(wall.blocks);
        wall.failWrite = end;
        assertFalse(togglePanel(wall, ORIGIN));
        assertEquals(mixed, wall.blocks);
    }

    @Test
    void standingPlayerCanCrossATwoHighOpeningAndCloseItByTheFrameFromEitherSide() {
        for (String name : BookshelfBlockTest.SHELVES) checkPassage(state(name + "_door"));
    }

    private static void checkPassage(BlockState door) {
        for (Direction front : Direction.Type.HORIZONTAL) {
            var wall = new Wall();
            var closed = door.with(FACING, front);
            wall.blocks.put(ORIGIN, closed);
            wall.blocks.put(ORIGIN.up(), closed.with(FACING, front.getOpposite()));
            var beside = ORIGIN.offset(front).offset(front.rotateYClockwise());
            wall.blocks.put(beside, Blocks.STONE.getDefaultState());
            var center = Vec3d.ofCenter(ORIGIN);
            var hit = closed.getOutlineShape(wall, ORIGIN).raycast(center.offset(front, 1),
                    center.offset(front.getOpposite(), 1), ORIGIN);
            assertNotNull(hit);
            assertEquals(front, hit.getSide());
            assertTrue(togglePanel(wall, hit.getBlockPos()));

            var lower = wall.state(ORIGIN);
            var upper = wall.state(ORIGIN.up());
            assertEquals(front, openingSide(lower));
            assertEquals(front, openingSide(upper));
            var frame = VoxelShapes.union(lower.getCollisionShape(wall, ORIGIN),
                    upper.getCollisionShape(wall, ORIGIN.up()).offset(0, 1, 0));
            // Sweep the full passage in both directions, including close to each jamb.
            double foot = 3 / 64.0, halfWidth = .6f / 2;
            for (double across : new double[]{.5 - .14, .5, .5 + .14}) {
                double min = across - halfWidth, max = across + halfWidth;
                var passage = front.getAxis() == Direction.Axis.Z
                        ? VoxelShapes.cuboid(min, foot, -1, max, foot + 1.8f, 2)
                        : VoxelShapes.cuboid(-1, foot, min, 2, foot + 1.8f, max);
                assertFalse(VoxelShapes.matchesAnywhere(frame, passage, BooleanBiFunction.AND));
            }
            // The free jamb stays reachable from either side after the pull swings away.
            var jamb = center.offset(front.rotateYCounterclockwise(), 30.5 / 64.0);
            wall.occupant = new Box(ORIGIN.offset(front)); // Outside the opening, close to the leaf.
            for (var side : List.of(front.getOpposite(), front)) {
                if (side == front) assertTrue(togglePanel(wall, ORIGIN.up()));
                assertSame(lower, wall.state(ORIGIN));
                assertSame(side == front ? lower : upper, wall.state(ORIGIN.up()));
                var target = wall.state(ORIGIN).getOutlineShape(wall, ORIGIN).raycast(
                        jamb.offset(side, 1), jamb.offset(side.getOpposite(), 1), ORIGIN);
                assertNotNull(target);
                assertEquals(side, target.getSide());
                assertTrue(togglePanel(wall, target.getBlockPos()));
                assertSame(closed, wall.state(ORIGIN));
                assertSame(closed, wall.state(ORIGIN.up()));
            }
            assertSame(Blocks.STONE.getDefaultState(), wall.state(beside));
            assertEquals(8, wall.writes);
        }
    }

    @Test
    void aPlayerCanTurnBothWaysAndCloseTheDoorFromTheRearPassage() {
        for (String name : BookshelfBlockTest.SHELVES) {
            for (Direction front : Direction.Type.HORIZONTAL) {
                for (int width : List.of(1, 2, 3)) {
                    var wall = new Wall();
                    var door = state(name + "_door").with(FACING, front);
                    var along = front.getAxis() == Direction.Axis.Z ? Direction.EAST : Direction.SOUTH;
                    var last = ORIGIN.offset(along, width - 1);
                    for (int col = 0; col < width; col++) {
                        var at = ORIGIN.offset(along, col);
                        wall.blocks.put(at, door);
                        wall.blocks.put(at.up(), door.with(FACING, front.getOpposite()));
                    }
                    assertTrue(togglePanel(wall, last.up()));
                    // A player in the middle of the 3/4-block gap has 0.075 blocks of clearance.
                    var feet = Vec3d.ofBottomCenter(last).offset(front, -DoorSwing.DEPTH / 2);
                    var player = Box.of(feet.add(0, 1.8f / 2, 0), .6f, 1.8f, .6f);
                    assertSidePassage(wall, player, along, width);

                    var opened = Map.copyOf(wall.blocks);
                    wall.occupant = player.offset(.08 * front.getOffsetX(), 0, .08 * front.getOffsetZ());
                    assertFalse(togglePanel(wall, ORIGIN));
                    assertEquals(opened, wall.blocks);
                    wall.occupant = player;
                    assertTrue(togglePanel(wall, last.up()));
                    wall.blocks.values().forEach(closed -> assertSame(door, closed));
                    assertSidePassage(wall, player, along, width);
                }
            }
        }
    }

    private static void assertSidePassage(Wall wall, Box player, Direction along, int width) {
        for (var side : List.of(along, along.getOpposite())) {
            var sweep = player.stretch(width * side.getOffsetX(), 0, width * side.getOffsetZ());
            wall.blocks.forEach((pos, cell) -> {
                var local = sweep.offset(-pos.getX(), -pos.getY(), -pos.getZ());
                assertFalse(VoxelShapes.matchesAnywhere(cell.getCollisionShape(wall, pos),
                        VoxelShapes.cuboid(local), BooleanBiFunction.AND), cell::toString);
            });
        }
    }

    @Test
    void narrowDoorsHingeOnTheFixedLeftAndWideDoorsKeepBothOuterLeaves() {
        assertEquals(58 / 64.0, DoorSwing.NARROW.width);
        assertEquals(0, DoorSwing.NARROW.cos, 1e-8);
        assertEquals(1, DoorSwing.NARROW.sin, 1e-8);
        assertEquals(.25, DoorSwing.DEPTH);
        for (Direction front : Direction.Type.HORIZONTAL) {
            var left = front.rotateYClockwise();
            var right = left.getOpposite();
            for (boolean back : List.of(false, true)) {
                var open = oak.with(FACING, front).with(OPEN, true).with(SWING_BACK, back);
                var neighbour = open.with(FACING, front.getOpposite()).with(SWING_BACK, !back);
                var outward = back ? front.getOpposite() : front;
                var ends = Map.of(LEFT, left, RIGHT, right, TOP, Direction.UP, BOTTOM, Direction.DOWN);
                for (int mask = 0; mask < 16; mask++) {
                    var wall = new Wall();
                    wall.blocks.put(ORIGIN, open);
                    for (var end : ends.entrySet()) {
                        if ((mask & end.getKey()) == 0) wall.blocks.put(ORIGIN.offset(end.getValue()), neighbour);
                    }
                    assertEquals(mask, frameMask(open, wall, ORIGIN));
                    var shape = open.getCollisionShape(wall, ORIGIN);
                    var outline = open.getOutlineShape(wall, ORIGIN);
                    var culling = open.getCullingShape(wall, ORIGIN);
                    var axis = front.getAxis();
                    var rear = VoxelShapes.cuboid(new Box(0, 0, 0, 1, 1, 1).shrink(
                            outward.getOffsetX() * DoorSwing.DEPTH, 0, outward.getOffsetZ() * DoorSwing.DEPTH));
                    for (var geometry : List.of(shape, outline, culling)) {
                        assertFalse(VoxelShapes.matchesAnywhere(geometry, rear, BooleanBiFunction.AND));
                    }
                    for (var dimension : Direction.Axis.values()) {
                        assertTrue(culling.getMin(dimension) >= 0 && culling.getMax(dimension) <= 1);
                    }
                    assertSame(shape, outline);
                    boolean leaves = (mask & (LEFT | RIGHT)) != 0;
                    for (var geometry : List.of(shape, outline)) {
                        assertEquals(leaves && outward.getDirection() == Direction.AxisDirection.NEGATIVE,
                                geometry.getMin(axis) < 0);
                        assertEquals(leaves && outward.getDirection() == Direction.AxisDirection.POSITIVE,
                                geometry.getMax(axis) > 1);
                    }
                    boolean single = (mask & (LEFT | RIGHT)) == (LEFT | RIGHT);
                    var swing = single ? DoorSwing.NARROW : DoorSwing.WIDE;
                    if (single) {
                        double projection = outward.getDirection() == Direction.AxisDirection.POSITIVE
                                ? shape.getMax(axis) - 1 : -shape.getMin(axis);
                        assertEquals(58 / 64.0, projection, 1e-8);
                    }
                    for (var jamb : List.of(left, right)) {
                        // A single leaf hinges on the left viewed from the fixed swing side.
                        boolean present = single ? jamb == outward.rotateYClockwise()
                                : (mask & (jamb == left ? LEFT : RIGHT)) != 0;
                        for (double fraction : new double[]{.5, .96}) {
                            double s = swing.width * fraction, t = DoorSwing.DEPTH / 2;
                            double projection = swing.sin * s + swing.cos * t;
                            var point = Vec3d.ofCenter(ORIGIN)
                                    .offset(jamb, .5 - (3 / 64.0 + swing.cos * s - swing.sin * t))
                                    .offset(outward, .5 + projection);
                            var from = point.offset(outward, .01);
                            var to = point.offset(outward.getOpposite(), .01);
                            assertEquals(present, shape.raycast(from, to, ORIGIN) != null);
                            assertEquals(present, outline.raycast(from, to, ORIGIN) != null);
                            assertNull(culling.raycast(from, to, ORIGIN));
                        }
                    }
                }
            }
        }
    }

    @Test
    void aRectangularDoorChecksOneClosingSlabButNeverFillsAHoleInThePanel() {
        for (var front : Direction.Type.HORIZONTAL) {
            var wall = new Wall();
            var along = front.rotateYClockwise();
            var center = ORIGIN.offset(along).up();
            for (int i = 0; i < 3; i++) {
                for (int y = 0; y < 3; y++) {
                    wall.blocks.put(ORIGIN.offset(along, i).up(y), oak.with(FACING, front).with(OPEN, true));
                }
            }
            wall.occupant = Box.of(Vec3d.ofCenter(center).offset(front, .4), .1, .1, .1);
            assertFalse(togglePanel(wall, center.up()));
            assertEquals(1, wall.checks);
            assertEquals(0, wall.writes);
            wall.blocks.remove(center);
            wall.checks = 0;
            assertTrue(togglePanel(wall, center.up()));
            assertEquals(8, wall.checks);
            assertEquals(8, wall.writes);
        }
    }

    @Test
    void targetingReusesEmptyCellsOnlyAlongOneRayAndRetainsInsideHits() {
        for (var front : Direction.Type.HORIZONTAL) {
            var wall = new Wall();
            var eye = Vec3d.ofCenter(ORIGIN);
            var end = eye.offset(front, 5);
            var miss = pickThroughAir(wall, eye, end, front);
            assertEquals(end, miss.getPos());
            // First 3x3 ring costs eight, the next four and then three
            // per step. Cell coordinates cross a chunk boundary here.
            // One upward lookup per visited voxel targets low lamps and sloping stair undersides.
            assertTrue(wall.reads <= 24 + 6, () -> "redundant probes: " + wall.reads);
            var open = oak.with(FACING, front).with(OPEN, true);
            wall.blocks.put(ORIGIN, open);
            // Start inside the projecting single-width door. Both the
            // vanilla shape and the cached representation must agree.
            var from = eye.offset(front, .9).offset(front.rotateYClockwise(), .55);
            var to = from.offset(front, 2);
            var expected = open.getOutlineShape(wall, ORIGIN).raycast(from, to, ORIGIN);
            assertNotNull(expected);
            assertTrue(expected.isInsideBlock());
            var hit = pickThroughAir(wall, from, to, front);
            assertEquals(expected.getPos(), hit.getPos());
            assertEquals(expected.getSide(), hit.getSide());
            assertEquals(ORIGIN, hit.getBlockPos());
            assertTrue(hit.isInsideBlock());
        }
    }

    @Test
    void raysParallelToTheWallPickEitherFaceFromHingeToPullAndUseTheOwningJamb() {
        for (Direction front : Direction.Type.HORIZONTAL) {
            for (boolean back : List.of(false, true)) {
                var open = oak.with(FACING, front).with(OPEN, true).with(SWING_BACK, back);
                var outward = openingSide(open);
                var left = outward.rotateYClockwise();
                for (int sides : List.of(LEFT, RIGHT, LEFT | RIGHT)) {
                    var wall = new Wall();
                    wall.blocks.put(ORIGIN, open);
                    var jamb = (sides & LEFT) != 0 ? left : left.getOpposite();
                    boolean single = sides == (LEFT | RIGHT);
                    if (!single) wall.blocks.put(ORIGIN.offset(jamb.getOpposite()), open);
                    var swing = single ? DoorSwing.NARROW : DoorSwing.WIDE;
                    for (double fraction : new double[]{.05, .5, .98}) {
                        double s = swing.width * fraction, t = DoorSwing.DEPTH / 2;
                        var point = Vec3d.ofCenter(ORIGIN)
                                .offset(jamb, .5 - (3 / 64.0 + swing.cos * s - swing.sin * t))
                                .offset(outward, .5 + swing.sin * s + swing.cos * t);
                        for (Direction view : List.of(jamb, jamb.getOpposite())) {
                            var eye = point.offset(view, -.48);
                            var hit = pickThroughAir(wall, eye, point.offset(view, .48), view);
                            assertEquals(HitResult.Type.BLOCK, hit.getType());
                            assertEquals(ORIGIN, hit.getBlockPos());
                            assertEquals(view.getOpposite(), hit.getSide());
                            var exact = open.getOutlineShape(wall, ORIGIN).raycast(eye, point, ORIGIN);
                            assertNotNull(exact);
                            assertEquals(exact.getPos(), hit.getPos());

                            var use = DoorTargeting.interactionHit(wall, hit);
                            assertEquals(ORIGIN, use.getBlockPos());
                            assertEquals(hit.getSide(), use.getSide());
                            assertEquals(Vec3d.ofCenter(ORIGIN).offset(outward, .5).offset(jamb, .5 - 1.5 / 64),
                                    use.getPos());
                            assertSame(use, DoorTargeting.interactionHit(wall, use));
                        }
                    }
                }
            }
        }
    }

    @Test
    void diagonalTipCanBePickedButNeverThroughANearerWall() {
        for (Direction front : Direction.Type.HORIZONTAL) {
            var wall = new Wall();
            var door = walnut.with(FACING, front).with(OPEN, true);
            wall.blocks.put(ORIGIN, door);
            var jamb = front.rotateYClockwise();
            var center = Vec3d.ofCenter(ORIGIN);
            // Neither the owner nor the cell directly in front of it is crossed.
            var eye = center.offset(jamb, .60).offset(front, 2.25);
            var end = eye.offset(front, -1.5);
            var tip = pickThroughAir(wall, eye, end, front.getOpposite());
            assertEquals(ORIGIN, tip.getBlockPos());
            assertEquals(front, tip.getSide());
            assertEquals(1.75 - DoorSwing.NARROW.width, eye.distanceTo(tip.getPos()), 1e-7);

            var stop = eye.offset(front, -.5);
            var wallHit = new BlockHitResult(stop, front, BlockPos.ofFloored(stop), false);
            assertSame(wallHit, DoorTargeting.pick(wall, eye, wallHit, null));
            assertSame(wallHit, DoorTargeting.interactionHit(wall, wallHit));
            assertEquals(HitResult.Type.MISS, pickThroughAir(wall, eye, stop, front.getOpposite()).getType());

            // From behind, vanilla can test the owner before the obstructing block.
            var stone = ORIGIN.offset(front);
            wall.blocks.put(stone, Blocks.STONE.getDefaultState());
            var behind = center.offset(jamb, .3);
            var through = center.offset(jamb, .58).offset(front, 1.45);
            var leaf = door.getOutlineShape(wall, ORIGIN).raycast(behind, through, ORIGIN);
            assertNotNull(leaf);
            var blocked = DoorTargeting.pick(wall, behind, leaf, null);
            assertEquals(stone, blocked.getBlockPos());
            assertEquals(front.getOpposite(), blocked.getSide());
        }
    }

    private static BlockHitResult pickThroughAir(Wall wall, Vec3d eye, Vec3d end, Direction view) {
        var miss = BlockHitResult.createMissed(end, view, BlockPos.ofFloored(end));
        return DoorTargeting.pick(wall, eye, miss, null);
    }

    @Test
    void bothSidesOfTheClosedPanelAndEveryOpenFrameMaskHaveMatchingHitAndCollisionShapes() {
        for (Direction front : Direction.Type.HORIZONTAL) {
            var closed = walnut.with(FACING, front);
            var open = closed.with(OPEN, true);
            var wall = new Wall();
            wall.blocks.put(ORIGIN, closed);
            var center = Vec3d.ofCenter(ORIGIN);
            assertTrue(Block.isShapeFullCube(ordinary.getCollisionShape(wall, ORIGIN)));
            assertFalse(closed.isSolidBlock(wall, ORIGIN));
            assertFalse(closed.shouldSuffocate(wall, ORIGIN));
            assertFalse(closed.shouldBlockVision(wall, ORIGIN));
            assertTrue(closed.isTransparent(wall, ORIGIN));
            assertEquals(0, closed.getOpacity(wall, ORIGIN));
            var slab = new Box(0, 0, 0, 1, 1, 1).shrink(
                    -front.getOffsetX() * .75, 0, -front.getOffsetZ() * .75);
            for (var cell : List.of(closed, closed.with(SWING_BACK, true))) {
                assertEquals(front, openingSide(cell));
                assertEquals(List.of(slab), cell.getCollisionShape(wall, ORIGIN).getBoundingBoxes());
                assertEquals(List.of(slab), cell.getOutlineShape(wall, ORIGIN).getBoundingBoxes());
                assertEquals(List.of(slab), cell.getCullingShape(wall, ORIGIN).getBoundingBoxes());
            }
            checkRays(closed.getOutlineShape(wall, ORIGIN), front, center, true);

            var ends = Map.of(LEFT, front.rotateYClockwise(), RIGHT, front.rotateYCounterclockwise(),
                    TOP, Direction.UP, BOTTOM, Direction.DOWN);
            wall.blocks.put(ORIGIN, open);
            assertFalse(open.isOpaque());
            assertFalse(open.isReplaceable());
            assertFalse(open.canReplace(null));
            var stone = ORIGIN.offset(front);
            wall.blocks.put(stone, Blocks.STONE.getDefaultState());
            for (int mask = 0; mask < 16; mask++) {
                for (var end : ends.entrySet()) {
                    wall.blocks.put(ORIGIN.offset(end.getValue()), (mask & end.getKey()) == 0
                            ? open.with(FACING, front.getOpposite()).with(SWING_BACK, true) : closed);
                }
                assertEquals(mask, frameMask(open, wall, ORIGIN));
                assertTrue(Block.shouldDrawSide(wall.state(stone), wall, stone, front.getOpposite(), ORIGIN));
                assertFalse(open.isSolidBlock(wall, ORIGIN));
                assertEquals(0, open.getOpacity(wall, ORIGIN));
                var outline = open.getOutlineShape(wall, ORIGIN);
                var collision = open.getCollisionShape(wall, ORIGIN);
                var culling = open.getCullingShape(wall, ORIGIN);
                assertTrue(culling.isEmpty(), "Open frames never cull a neighbour during lighting");
                for (var shape : List.of(outline, collision)) {
                    assertEquals(mask == 0, shape.isEmpty());
                    checkRays(shape, front, center, false);
                    for (var end : ends.entrySet()) {
                        checkRays(shape, front, center.offset(end.getValue(), 31 / 64.0), (mask & end.getKey()) != 0);
                    }
                }
                // The pull is on the moving leaf. No invisible target stays beside either jamb.
                for (var edge : List.of(ends.get(LEFT), ends.get(RIGHT))) {
                    var oldPull = center.offset(edge, 28 / 64.0).offset(Direction.UP, 22 / 64.0);
                    checkRays(outline, front, oldPull, false);
                    checkRays(collision, front, oldPull, false);
                }
            }
        }
    }

    private static void checkRays(VoxelShape shape, Direction front, Vec3d point, boolean hit) {
        for (var side : List.of(front, front.getOpposite())) {
            // Stay inside the frame, independently of any outward-projecting leaves.
            var result = shape.raycast(point.offset(side, .495), point.offset(side.getOpposite(), .495), ORIGIN);
            assertEquals(hit, result != null, () -> side + " at " + point + " in " + shape);
        }
    }

    @Test
    void panelDoorsGrowFromOneBlockAndLeaveOneOrTwoPhysicalLeaves() {
        for (var door : Oikos.PANEL_DOORS) for (var face : Direction.Type.HORIZONTAL) {
            var right = face.rotateYCounterclockwise();
            for (var mount : PanelDoorBlock.Mount.values()) for (int width : new int[]{1,2,3,6}) {
                var wall = new Wall();
                var initial = door.getDefaultState().with(FACING, face).with(PanelDoorBlock.OFFSET, mount);
                assertEquals(15, frameMask(initial, wall, ORIGIN));
                for (int col = 0; col < width; col++) {
                    var base = ORIGIN.offset(right, col);
                    if (col != 0) assertSame(initial, door.placement(wall, base, right, right));
                    wall.blocks.put(base, initial);
                    assertSame(initial, door.placement(wall, base.up(), Direction.UP, right));
                    wall.blocks.put(base.up(), initial.with(PanellingBlock.PART, PanellingBlock.Part.TOP));
                }
                var last = ORIGIN.offset(right, width-1);
                var middle = Vec3d.ofCenter(ORIGIN).offset(right, (width-1)/2.0)
                        .offset(face, .5-mount.depth/64.0);
                var player = new Box(middle.x-.3, ORIGIN.getY(), middle.z-.3,
                        middle.x+.3, ORIGIN.getY()+1.8, middle.z+.3).expand(
                        Math.abs(face.getOffsetX())*1.2,0,Math.abs(face.getOffsetZ())*1.2);
                wall.denied = last.up();
                assertFalse(togglePanel(wall, ORIGIN));
                assertEquals(0, wall.writes);
                wall.denied = null;
                assertTrue(togglePanel(wall, last));
                int leaves = 0;
                for (var cell : wall.blocks.entrySet()) {
                    assertTrue(isOpen(cell.getValue()));
                    var pos = cell.getKey();
                    var shape = cell.getValue().getCollisionShape(wall, pos);
                    for (var box : shape.getBoundingBoxes()) assertFalse(box.offset(pos).intersects(player));
                    if (pos.getY() != ORIGIN.getY()) continue;
                    if (pos.equals(ORIGIN) || pos.equals(last)) {
                        leaves++;
                        var toward = pos.equals(ORIGIN) ? right.getOpposite() : right;
                        var probe = Vec3d.ofCenter(pos).offset(toward, .375).offset(face, 1-mount.depth/64.0);
                        assertTrue(shape.getBoundingBoxes().stream().anyMatch(box -> box.offset(pos).contains(probe)));
                    } else assertTrue(shape.isEmpty());
                }
                assertEquals(Math.min(width, 2), leaves);
                wall.occupant = player;
                assertFalse(togglePanel(wall, ORIGIN));
                wall.occupant = null;
                assertTrue(togglePanel(wall, last.up()));
                assertTrue(wall.blocks.values().stream().noneMatch(BookshelfDoorBlock::isOpen));
                var moved = initial.cycle(PanelDoorBlock.OFFSET);
                assertTrue(editPanel(wall, ORIGIN, moved));
                assertTrue(wall.blocks.values().stream().allMatch(s -> s.get(PanelDoorBlock.OFFSET) == moved.get(PanelDoorBlock.OFFSET)));
                assertEquals(PanellingBlock.Part.TOP,wall.state(last.up()).get(PanellingBlock.PART));
            }
        }
    }

    @Test void turningAnAssemblyKeepsItsWidthAndClosesOnlyTheIntendedPassage() {
        var door = Oikos.PANEL_DOORS.get(0).getDefaultState();
        var wall = new Wall();
        wall.blocks.put(ORIGIN, door);
        wall.blocks.put(ORIGIN.west(), door);
        wall.blocks.put(ORIGIN.east(), door.with(PanelDoorBlock.OFFSET,PanelDoorBlock.Mount.FRONT));
        assertTrue(editPanel(wall, ORIGIN, door.with(FACING,Direction.EAST)));
        assertEquals(Direction.SOUTH,wall.state(ORIGIN).get(FACING));
        assertSame(wall.state(ORIGIN),wall.state(ORIGIN.west()));
        assertEquals(Direction.NORTH,wall.state(ORIGIN.east()).get(FACING));
        wall.blocks.clear();
        for (var offset : List.of(PanelDoorBlock.Mount.ARCH, PanelDoorBlock.Mount.REVEAL, PanelDoorBlock.Mount.ARCH_CENTRE)) {
            var inset = door.with(PanelDoorBlock.OFFSET,offset);
            wall.blocks.put(ORIGIN,inset);
            assertEquals(offset.depth, PanelDoorBlock.depth(wall, ORIGIN, inset));
            var eye = Vec3d.ofCenter(ORIGIN).offset(Direction.NORTH,2);
            var end = eye.offset(Direction.SOUTH,5);
            var hit = pickThroughAir(wall,eye,end,Direction.SOUTH);
            assertEquals(HitResult.Type.BLOCK, hit.getType());
            assertEquals(ORIGIN,hit.getBlockPos());
            assertEquals(ORIGIN.getZ()+(offset.depth-4)/64.0,hit.getPos().z,1e-6);
            assertEquals(ORIGIN.getZ()+1,DoorTargeting.interactionHit(wall,hit).getPos().z,1e-6);
        }
    }

    @Test void changingOffsetJoinsCarvingsAndOpenStateAcrossTheNewSeam() {
        var wall = new Wall();
        var door = Oikos.PANEL_DOORS.get(0).getDefaultState();
        var other = door.with(PanelDoorBlock.OFFSET, PanelDoorBlock.Mount.FRONT).with(OPEN, true);
        wall.blocks.put(ORIGIN, door);
        wall.blocks.put(ORIGIN.up(), other);
        wall.blocks.put(ORIGIN.up().east(), other);
        wall.denied = ORIGIN.up().east();
        assertFalse(editPanel(wall, ORIGIN, other.with(OPEN, false)));
        assertEquals(0, wall.writes);
        wall.denied = null;
        assertTrue(editPanel(wall, ORIGIN, other.with(OPEN, false)));
        assertEquals(PanellingBlock.Part.BOTTOM, wall.state(ORIGIN).get(PanellingBlock.PART));
        assertEquals(PanellingBlock.Part.TOP, wall.state(ORIGIN.up()).get(PanellingBlock.PART));
        assertEquals(PanellingBlock.Part.SINGLE, wall.state(ORIGIN.up().east()).get(PanellingBlock.PART));
        assertTrue(wall.blocks.values().stream().noneMatch(BookshelfDoorBlock::isOpen));
        assertTrue(togglePanel(wall, ORIGIN.up().east()));
        assertTrue(wall.blocks.values().stream().allMatch(BookshelfDoorBlock::isOpen));
    }

    @Test void remountAndClosureCheckTheActualGeorgianTimberPosition() {
        for (var front : Direction.Type.HORIZONTAL) {
            var wall = new Wall();
            var door = state("oak_modern_panel_door").with(FACING, front);
            var flush = door.with(PanelDoorBlock.OFFSET, PanelDoorBlock.Mount.ARCH);
            var behind = ORIGIN.offset(front.getOpposite());
            var frame = state("walnut_georgian_arch");
            wall.blocks.put(ORIGIN, door);
            wall.blocks.put(behind, frame.with(FACING, front.rotateYClockwise()));
            assertEquals(68, PanelDoorBlock.depth(wall, ORIGIN, flush));
            wall.blocks.put(behind, frame.with(FACING, front.getOpposite()));
            assertEquals(64, PanelDoorBlock.depth(wall, ORIGIN, flush));

            // Inside the projecting front half of the leaf, outside the ordinary arch mount.
            var atJamb = Box.of(Vec3d.ofCenter(ORIGIN).offset(front,-30/64.),.01,.1,.01);
            wall.occupant = atJamb;
            assertFalse(editPanel(wall,ORIGIN,flush));
            assertSame(door, wall.state(ORIGIN));
            wall.occupant = null;
            assertTrue(editPanel(wall,ORIGIN,flush));
            assertTrue(togglePanel(wall,ORIGIN));
            wall.occupant = atJamb;
            assertFalse(togglePanel(wall,ORIGIN));
            // Clear of the rear timber face, still within the ordinary mount.
            var behindJamb = Box.of(Vec3d.ofCenter(ORIGIN).offset(front,-38/64.),.01,.1,.01);
            wall.occupant = behindJamb;
            assertTrue(togglePanel(wall,ORIGIN));
            assertSame(flush, wall.state(ORIGIN));

            // A missing arch section changes only that leaf's depth, whichever half was clicked.
            var across = front.rotateYClockwise();
            var other = ORIGIN.offset(across);
            wall.blocks.put(other,flush);
            assertTrue(togglePanel(wall,other));
            wall.occupant = atJamb;
            assertFalse(togglePanel(wall,other));
            wall.occupant = behindJamb.offset(across.getOffsetX(),0,across.getOffsetZ());
            assertFalse(togglePanel(wall,ORIGIN));
            wall.occupant = behindJamb;
            assertTrue(togglePanel(wall,other));
        }
    }

    @Test void archOffsetChecksBothSidesOfTheRevealBeforeMovingTheWholeDoor() {
        for (var offset : List.of(PanelDoorBlock.Mount.ARCH, PanelDoorBlock.Mount.REVEAL, PanelDoorBlock.Mount.ARCH_CENTRE)) {
            var wall = new Wall();
            var door = Oikos.PANEL_DOORS.get(0).getDefaultState().with(FACING, Direction.NORTH);
            var inset = door.with(PanelDoorBlock.OFFSET, offset);
            wall.blocks.put(ORIGIN, door);
            wall.blocks.put(ORIGIN.east(), door);
            wall.denied = ORIGIN.east().south();
            assertFalse(editPanel(wall, ORIGIN, inset));
            assertEquals(0, wall.writes);
            wall.denied = null;
            assertTrue(editPanel(wall, ORIGIN, inset));
            wall.unloaded = ORIGIN.south();
            assertFalse(togglePanel(wall, ORIGIN.east()));
            wall.unloaded = null;
            wall.denied = ORIGIN.north();
            assertFalse(editPanel(wall, ORIGIN.east(), inset.with(FACING, Direction.EAST)));
            assertEquals(2, wall.writes);
            assertSame(inset, wall.state(ORIGIN));
            assertSame(inset, wall.state(ORIGIN.east()));
        }
    }

    @Test void furnitureEditsStopAtGapsChangesOfDepthAndProtectedPieces() {
        var desk = state("oak_georgian_dressing_table").with(FACING,Direction.NORTH);
        var mirror = state("walnut_gothic_mirror").with(FACING,Direction.NORTH);
        var table = state("walnut_modern_table");
        for (var original : List.of(desk,mirror,table)) {
            var wall = new Wall();
            var target = original == table ? table.cycle(TableBlock.HEIGHT) : original.with(FACING,Direction.EAST);
            var end = ORIGIN.east(3);
            for (int i=0; i<=3; i++) wall.blocks.put(ORIGIN.east(i),original);
            wall.blocks.put(ORIGIN.east(5),original);
            if (original == mirror) {
                wall.blocks.put(ORIGIN.up(),mirror);
                wall.blocks.put(ORIGIN.west(),mirror);
                wall.blocks.put(ORIGIN.west().south(),state("oak_georgian_panelling").with(FACING,Direction.NORTH));
            }
            if (original == table) wall.blocks.put(ORIGIN.south(),table);
            wall.denied = end;
            assertFalse(FurnitureCluster.edit(wall,ORIGIN,target));
            assertEquals(0,wall.writes);
            wall.denied = null;
            wall.failWrite = end;
            assertFalse(FurnitureCluster.edit(wall,ORIGIN,target));
            assertSame(original,wall.state(ORIGIN));
            wall.failWrite = null;
            assertTrue(FurnitureCluster.edit(wall,ORIGIN,target));
            assertSame(original,wall.state(ORIGIN.east(5)));
            for (int i=0; i<=3; i++) assertSame(original == table ? target : original.with(FACING,Direction.SOUTH),
                    wall.state(ORIGIN.east(i)));
            if (original == mirror) {
                assertSame(mirror,wall.state(ORIGIN.west()));
                assertSame(wall.state(ORIGIN),wall.state(ORIGIN.up()));
            }
            if (original == table) assertSame(target,wall.state(ORIGIN.south()));
        }
    }

    /** In-memory block and permission queries. The production code performs the entire traversal. */
    private static final class Wall implements PanelAccess, BlockView {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();
        BlockPos unloaded, denied, failWrite;
        Box occupant;
        int writes, reads, checks;

        public int getBottomY() { return -64; }
        public int getHeight() { return 384; }
        public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        public FluidState getFluidState(BlockPos pos) { return state(pos).getFluidState(); }
        public BlockState getBlockState(BlockPos pos) { reads++; return state(pos); }
        public boolean inBounds(BlockPos pos) { return !isOutOfHeightLimit(pos); }
        public boolean loaded(BlockPos pos) { return !pos.equals(unloaded); }
        public boolean mayModify(BlockPos pos) { return !pos.equals(denied); }
        public boolean occupied(Box closing) {
            checks++;
            return occupant != null && closing.intersects(occupant);
        }

        public BlockState state(BlockPos pos) {
            assertTrue(inBounds(pos) && loaded(pos), pos::toString);
            return blocks.getOrDefault(pos, Blocks.AIR.getDefaultState());
        }

        public boolean set(BlockPos pos, BlockState state) {
            if (pos.equals(failWrite)) return false;
            writes++;
            blocks.put(pos.toImmutable(), state);
            return true;
        }
    }
}
