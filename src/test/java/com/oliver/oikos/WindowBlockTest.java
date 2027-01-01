package com.oliver.oikos;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Properties;
import net.minecraft.state.property.Property;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.oliver.oikos.WindowBlock.*;
import static com.oliver.oikos.WindowFrenchGeorgianBlock.Piece.*;
import static com.oliver.oikos.WindowGothicBlock.Wing;
import static org.junit.jupiter.api.Assertions.*;

class WindowBlockTest {
    private static final BlockPos P = new BlockPos(15, 64, -16);

    @BeforeAll static void register() { BookshelfBlockTest.registerFurniture(); }

    private static final class Wall implements BlockView, BookshelfDoorBlock.PanelAccess {
        final Map<BlockPos, BlockState> cells = new HashMap<>();
        BlockPos denied, unloaded, refused, replaced;
        int writes;

        public int getBottomY() { return -64; }
        public int getHeight() { return 384; }
        public BlockEntity getBlockEntity(BlockPos pos) { throw new AssertionError(); }
        public FluidState getFluidState(BlockPos pos) { throw new AssertionError(); }
        public BlockState getBlockState(BlockPos pos) { return state(pos); }
        public boolean inBounds(BlockPos pos) { return !isOutOfHeightLimit(pos); }
        public boolean loaded(BlockPos pos) { return !pos.equals(unloaded); }
        public boolean mayModify(BlockPos pos) { return !pos.equals(denied); }
        public boolean occupied(Box box) { return false; }
        public BlockState state(BlockPos pos) {
            assertTrue(inBounds(pos) && loaded(pos));
            return cells.getOrDefault(pos, Blocks.AIR.getDefaultState());
        }
        public boolean set(BlockPos pos, BlockState state) {
            assertTrue(loaded(pos) && mayModify(pos));
            if (pos.equals(refused)) {
                if (replaced != null) cells.put(replaced, Blocks.STONE.getDefaultState());
                return false;
            }
            assertNotSame(state(pos), state);
            writes++;
            cells.put(pos.toImmutable(), state);
            return true;
        }
    }

    @Test void allStylesStoreOnlyTheControlsAndTransformCornersWithTheFrame() {
        assertEquals(15, Oikos.WINDOWS.size());
        for (var block : Oikos.WINDOWS.values()) {
            var states = block.getStateManager().getStates();
            assertEquals(block instanceof WindowGothicBlock ? 288 : 432, states.size());
            for (var state : states) {
                assertSame(state, NbtHelper.toBlockState(Registries.BLOCK.getReadOnlyWrapper(), NbtHelper.fromBlockState(state)));
                assertEquals(List.of(GLASS, SILL_SIDE, FACING, OPEN),
                        DebugStickProperties.visible(state.getProperties(), state, null, P));
                var turn = secondaryFacing(state);
                for (var mirror : BlockMirror.values()) {
                    var changed = state.mirror(mirror);
                    assertSame(state, changed.mirror(mirror));
                    if (turn != null) assertSame(mirror.apply(turn), secondaryFacing(changed));
                }
                for (var rotation : BlockRotation.values()) {
                    var changed = state.rotate(rotation);
                    assertEquals(rotation.rotate(state.get(FACING)), changed.get(FACING));
                    if (turn != null) assertSame(rotation.rotate(turn), secondaryFacing(changed));
                }
            }
        }
    }

    @Test void allStylesSitFlushAgainstQuarterDepthBoardsAndPanelling() {
        for (var block : Oikos.WINDOWS.values()) for (var face : Direction.Type.HORIZONTAL) {
            var board = Oikos.POLISHED.get(block.wood + "_polished_layer_vertical").getDefaultState().with(FACING, face);
            var supports = new java.util.ArrayList<>(List.of(board));
            for (var panel : Oikos.PANELLING) {
                if (panel.wood().equals(block.wood)) supports.add(panel.getDefaultState().with(FACING, face.getOpposite()));
            }
            assertTrue(supports.size() > 1);
            for (var side : Direction.values()) for (var support : supports) {
                var wall = new Wall();
                var at = P.offset(side.getOpposite());
                var layer = support.with(Properties.LAYERS, 2);
                wall.cells.put(at, layer);
                var placed = block.placement(wall, P, side, face.getOpposite(), Vec3d.ofCenter(P), false);
                if (side.getAxis() == face.getAxis()) {
                    assertEquals(side, placed.get(FACING));
                } else {
                    assertEquals(face, placed.get(FACING));
                    assertEquals(layer.getCollisionShape(wall, at).getBoundingBoxes(),
                            placed.getCollisionShape(wall, P).getBoundingBoxes());
                    wall.cells.put(at, support);
                    var thin = block.placement(wall, P, side, face.getOpposite(), Vec3d.ofCenter(P), true);
                    assertEquals(side.getAxis().isVertical() ? face.getOpposite() : side, thin.get(FACING));
                    assertTrue(thin.get(OPEN));
                }
            }
        }
    }

    @Test void aCornerOnlyFitsAtTheFreeEndAndContinuesInEitherPlane() {
        for (var block : Oikos.WINDOWS.values()) for (var face : Direction.Type.HORIZONTAL) {
            var state = block.getDefaultState().with(FACING, face).with(OPEN, true)
                    .with(GLASS, Glass.TWO_WAY_REVERSED).with(SILL_SIDE, SillSide.INWARD);
            var wall = new Wall();
            var right = face.rotateYClockwise();
            var left = face.rotateYCounterclockwise();
            wall.cells.put(P.offset(left), state);
            assertNull(block.corner(wall, P, state, face, left, true, false));
            assertNull(block.corner(wall, P, state, face, right, true, true));
            assertNull(block.corner(wall, P, state, Direction.UP, right, true, false));
            var corner = block.corner(wall, P, state, face, right, true, false);
            assertSame(corner, block.corner(wall, P, state, right, face, false, false));
            assertNull(block.corner(wall, P, state, right, face, false, true));
            assertEquals(right, secondaryFacing(corner));
            assertNull(block.corner(wall, P, corner, face, right, true, false));
            wall.cells.put(P, corner);
            for (var plane : List.of(face, right)) {
                var next = block.placement(wall, P.up(), Direction.UP, plane, Vec3d.ofCenter(P.up()), false);
                assertEquals(plane, next.get(FACING));
                assertNull(secondaryFacing(next));
                assertEquals(Glass.TWO_WAY_REVERSED, next.get(GLASS));
                assertEquals(SillSide.INWARD, next.get(SILL_SIDE));
                assertTrue(next.get(OPEN));
            }
        }
    }

    private static <T extends Comparable<T>> void cycleRun(Wall wall, List<BlockPos> run, Property<T> property) {
        var seed = run.get(0);
        var target = wall.state(seed).cycle(property);
        assertTrue(edit(wall, seed, target));
        for (var pos : run) assertEquals(target.get(property), wall.state(pos).get(property));
    }

    @Test void differentArmsToggleTogetherButParallelAndMismatchedWindowsStaySeparate() {
        for (var block : Oikos.WINDOWS.values()) {
            var wall = new Wall();
            var state = block.getDefaultState();
            wall.cells.put(P, block.turn(state, true));
            wall.cells.put(P.west(), state);
            wall.cells.put(P.south(), state.with(FACING, Direction.EAST));
            wall.cells.put(P.south().up(), state.with(FACING, Direction.EAST));
            wall.cells.put(P.north(), state);
            var other = Oikos.WINDOWS.values().stream().filter(b -> b != block).findFirst().orElseThrow().getDefaultState();
            wall.cells.put(P.west(2), other);
            var run = List.of(P.west(), P, P.south(), P.south().up());
            cycleRun(wall, run, OPEN);
            cycleRun(wall, run, GLASS);
            cycleRun(wall, run, SILL_SIDE);
            assertEquals(Direction.EAST, secondaryFacing(wall.state(P)));
            assertTrue(edit(wall, P, wall.state(P).with(FACING, Direction.WEST)));
            assertEquals(Direction.SOUTH, wall.state(P).get(FACING));
            assertEquals(Direction.WEST, secondaryFacing(wall.state(P)));
            assertEquals(Direction.WEST, wall.state(P.south()).get(FACING));
            assertSame(state, wall.state(P.north()));
            assertSame(other, wall.state(P.west(2)));
        }
    }

    @Test void turningAWideAssemblyKeepsBothArmsInTheirPlanes() {
        for (var block : Oikos.WINDOWS.values()) for (var face : Direction.Type.HORIZONTAL) {
            for (boolean right : List.of(false, true)) {
                var wall = new Wall();
                var corner = block.turn(block.getDefaultState().with(FACING, face), right);
                var arm = secondaryFacing(corner);
                wall.cells.put(P, corner);
                wall.cells.put(P.offset(face.getOpposite()), block.getDefaultState().with(FACING, arm));
                assertTrue(edit(wall, P, corner.with(FACING, face.rotateYClockwise())));
                assertEquals(face.getOpposite(), wall.state(P).get(FACING));
                assertEquals(arm.getOpposite(), secondaryFacing(wall.state(P)));
                assertEquals(arm.getOpposite(), wall.state(P.offset(face.getOpposite())).get(FACING));
            }
        }
    }

    @Test void editsPreflightTheWholeRunAndRollBackOnlyTheChangesTheyOwn() {
        for (var block : Oikos.WINDOWS.values()) {
            var wall = new Wall();
            var state = block.getDefaultState();
            wall.cells.put(P, state);
            wall.cells.put(P.up(), state);
            wall.cells.put(P.up(2), state);
            wall.denied = P.up(2);
            assertFalse(edit(wall, P, state.cycle(OPEN)));
            wall.denied = null;
            wall.unloaded = P.up(3);
            assertFalse(edit(wall, P, state.cycle(OPEN)));
            assertEquals(0, wall.writes);
            wall.unloaded = null;
            wall.refused = P.up(2);
            wall.replaced = P;
            assertFalse(edit(wall, P, state.cycle(OPEN)));
            assertSame(Blocks.STONE.getDefaultState(), wall.state(P));
            assertSame(state, wall.state(P.up()));
        }
    }

    @Test void projectingLedgesMatchEachProfileWithoutExtendingCollision() {
        for (var block : Oikos.WINDOWS.values()) {
            if (!(block instanceof WindowGothicBlock)) continue;
            double projection = switch (block.style) {
                case "modern" -> 2.27;
                case "romanesque" -> 2.4;
                case "byzantine" -> 2.29;
                default -> 2.25;
            };
            for (var face : Direction.Type.HORIZONTAL) for (var side : SillSide.values())
                for (var join : WindowGothicBlock.Join.values()) for (boolean open : List.of(true, false)) {
                    var state = block.getDefaultState().with(FACING, face).with(SILL_SIDE, side)
                            .with(OPEN, open).with(WindowGothicBlock.JOIN, join);
                    var wall = new Wall();
                    wall.cells.put(P, state);
                    for (int height = 1; height <= 2; height++) {
                        if (height == 2) wall.cells.put(P.up(), state);
                        var outline = state.getOutlineShape(wall, P);
                        assertSame(outline, state.getOutlineShape(wall, P));
                        var collision = state.getCollisionShape(wall, P);
                        assertTrue(collision.getMin(Direction.Axis.Y) >= 0);
                        assertEquals(side != SillSide.NONE && block.style.equals("gothic") ? -.875 / 16 : 0,
                                outline.getMin(Direction.Axis.Y), .0001);
                        if (join == WindowGothicBlock.Join.HINGE_LEFT && !open) {
                            double min = side == SillSide.OUTWARD ? -projection : 0;
                            double max = side == SillSide.INWARD ? 4 + projection : 4;
                            boolean reverse = face.getDirection() == Direction.AxisDirection.POSITIVE;
                            assertEquals((reverse ? 16 - max : min) / 16, outline.getMin(face.getAxis()), .0001);
                            assertEquals((reverse ? 16 - min : max) / 16, outline.getMax(face.getAxis()), .0001);
                            assertEquals(.25, collision.getMax(face.getAxis()) - collision.getMin(face.getAxis()), .0001);
                        }
                    }
                }
        }
    }

    @Test void stackedRowsKeepTheHeadAndOnlySwingTheOutsideLeaves() {
        for (var block : Oikos.WINDOWS.values()) for (var face : Direction.Type.HORIZONTAL) {
            var open = block.getDefaultState().with(FACING, face).with(OPEN, true);
            var right = face.rotateYClockwise();
            var wall = new Wall();
            for (int i = -1; i <= 1; i++) for (int y = 0; y < 3; y++) wall.cells.put(P.offset(right, i).up(y), open);
            assertTrue(open.getCollisionShape(wall, P.up()).isEmpty());
            assertFalse(open.getOutlineShape(wall, P.up()).isEmpty());
            assertFalse(open.getCollisionShape(wall, P).isEmpty());
            assertEquals(1.5 / 16, open.getCollisionShape(wall, P).getMax(Direction.Axis.Y), .0001);
            assertTrue(open.with(SILL_SIDE, SillSide.NONE).getCollisionShape(wall, P).isEmpty());
            assertFalse(open.getCollisionShape(wall, P.up(2)).isEmpty());
            if (block instanceof WindowFrenchGeorgianBlock) {
                assertEquals(4.852 / 16, open.getCollisionShape(wall, P.up(2)).getMin(Direction.Axis.Y), .0001);
            }
            for (int sign : new int[]{-1, 1}) {
                var end = P.offset(right, sign);
                var sash = open.getCollisionShape(wall, end.up());
                double width = sash.getMax(right.getAxis()) - sash.getMin(right.getAxis());
                double span = switch (block.style) {
                    case "romanesque" -> 3.75;
                    case "byzantine" -> 4.4;
                    default -> 3.;
                };
                assertEquals(span / 16, width, .0001);
                if (block instanceof WindowGothicBlock && !block.style.equals("gothic")) {
                    // A single casement has no invisible Gothic post on its free side.
                    var lone = new Wall();
                    var hinge = sign < 0 ? WindowGothicBlock.Join.HINGE_RIGHT : WindowGothicBlock.Join.HINGE_LEFT;
                    var one = open.with(WindowGothicBlock.JOIN, hinge);
                    for (int y = 0; y < 3; y++) lone.cells.put(P.up(y), one);
                    assertSame(sash, one.getCollisionShape(lone, P.up()));
                    assertSame(sash, one.getOutlineShape(lone, P.up()));
                    assertSame(open.getCollisionShape(wall, end.up(2)), one.getCollisionShape(lone, P.up(2)));
                }
                assertFalse(open.getCollisionShape(wall, end).isEmpty());
                assertSame(open.getCollisionShape(wall, end), open.getCollisionShape(wall, end));
                if (block instanceof WindowFrenchGeorgianBlock) {
                    var head = WindowFrenchGeorgianBlock.renderLayout(open, wall, end.up(2));
                    assertEquals(sign < 0 ? UPPER_MULTI_RH : UPPER_MULTI_LH, head.piece());
                    assertEquals(UPPER_SINGLE, WindowFrenchGeorgianBlock.renderLayout(open.cycle(OPEN), wall, end.up(2)).piece());
                    assertEquals(LOWER_MULTI_MID, WindowFrenchGeorgianBlock.layout(open, wall, P.up()).piece());
                } else {
                    var swing = sign < 0 ? Wing.RH : Wing.LH;
                    assertEquals(swing, WindowGothicBlock.layout(open, wall, end).wing());
                    assertEquals(swing, WindowGothicBlock.layout(open, wall, end.up(2)).topRail());
                    // A stepped head still receives its rail from the leaf on the row below.
                    wall.cells.remove(P.up(2));
                    assertEquals(swing, WindowGothicBlock.layout(open, wall, end.up(2)).topRail());
                    wall.cells.put(P.up(2), open);
                }
            }
            wall.cells.put(P, block.turn(open, false));
            var post = wall.state(P).getCollisionShape(wall, P);
            assertFalse(post.isEmpty());
            assertTrue(post.getBoundingBoxes().stream().noneMatch(box -> box.contains(.5, .5, .5)));
        }
    }
}
