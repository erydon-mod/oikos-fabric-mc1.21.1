package com.oliver.oikos;

import com.oliver.oikos.client.DoorTargeting;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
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

import static com.oliver.oikos.WineRackBlock.*;
import static org.junit.jupiter.api.Assertions.*;

class WineRackBlockTest {
    private static final BlockPos START = new BlockPos(15, 62, -16);

    @BeforeAll static void register() { BookshelfBlockTest.registerFurniture(); }

    private static final class Wall implements BlockView, BookshelfDoorBlock.PanelAccess {
        final Map<BlockPos, BlockState> cells = new HashMap<>();
        BlockPos denied, unloaded, refused, replaced;
        Box occupant;
        int writes;

        public int getBottomY() { return -64; }
        public int getHeight() { return 384; }
        public BlockEntity getBlockEntity(BlockPos pos) { throw new AssertionError(); }
        public FluidState getFluidState(BlockPos pos) { throw new AssertionError(); }
        public BlockState getBlockState(BlockPos pos) { return state(pos); }
        public boolean inBounds(BlockPos pos) { return !isOutOfHeightLimit(pos); }
        public boolean loaded(BlockPos pos) { return !pos.equals(unloaded); }
        public boolean mayModify(BlockPos pos) { return !pos.equals(denied); }
        public boolean occupied(Box box) { return occupant != null && occupant.intersects(box); }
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

    @Test void glazingAndLightingAreIndependentAtEveryFacing() {
        assertSame(Properties.OPEN, OPEN);
        assertSame(Properties.LIT, LIT);
        assertFalse(matches(null, null));
        for (var rack : Oikos.WINE_RACKS.values()) {
            assertFalse(rack.getDefaultState().get(OPEN));
            assertFalse(rack.getDefaultState().get(LIT));
            assertEquals(16, rack.getStateManager().getStates().size());
            for (var state : rack.getStateManager().getStates()) {
                assertFalse(matches(null, state));
                assertFalse(matches(state, null));
                assertTrue(matches(state, state.cycle(OPEN)));
                assertTrue(matches(state, state.cycle(LIT)));
                assertEquals(state.get(LIT) ? 12 : 0, state.getLuminance());
                assertEquals(state.getLuminance(), state.cycle(OPEN).getLuminance());
                assertTrue(SwitchLights.candidate(state));
                assertTrue(state.getCullingShape(null, START).isEmpty());
                assertTrue(state.isTransparent(null, START));
                assertEquals(0, state.getOpacity(null, START));
                for (var side : Direction.values()) assertTrue(state.getCullingFace(null, START, side).isEmpty());
                var box = state.getCollisionShape(null, START).getBoundingBox();
                assertEquals(.5, box.getLengthX() * box.getLengthY() * box.getLengthZ());
                assertEquals(box, state.cycle(OPEN).getCollisionShape(null, START).getBoundingBox());
                assertEquals(box, state.with(OPEN,false).getOutlineShape(null, START).getBoundingBox());
                for (var mirror : BlockMirror.values()) assertEquals(state.get(OPEN), state.mirror(mirror).get(OPEN));
                for (var turn : BlockRotation.values()) assertEquals(state.get(OPEN), state.rotate(turn).get(OPEN));
            }
        }
    }

    @Test void ordinaryClicksToggleWithEitherHandFullButPreservePlacementAndDebugging() {
        var tool = new ItemStack(Items.IRON_AXE);
        var torch = new ItemStack(Items.TORCH);
        var stick = new ItemStack(Items.DEBUG_STICK);
        var other = new ItemStack(Oikos.WINE_RACKS.get("walnut_wine_rack"));
        for (var state : Oikos.WINE_RACKS.get("oak_wine_rack").getStateManager().getStates()) {
            var rack = new ItemStack(state.getBlock());
            var front = state.get(FACING);
            for (var face : Direction.values()) {
                boolean glazed = face.getAxis() == front.getAxis();
                var point = Vec3d.ofCenter(START).offset(front, -.25).offset(face, glazed ? .25 : .5);
                var hit = new BlockHitResult(point,face,START,false);
                for (var main : List.of(ItemStack.EMPTY, tool, torch, stick, rack, other, Items.BUCKET.getDefaultStack())) {
                    for (var off : List.of(ItemStack.EMPTY, tool, torch, stick, rack, other)) {
                        boolean toggle = main != stick && off != stick && !main.isOf(Items.BUCKET)
                                && (glazed || main != rack && off != rack);
                        assertEquals(toggle, interaction(state, hit, Hand.MAIN_HAND, false, main, off));
                        assertFalse(interaction(state, hit, Hand.OFF_HAND, false, main, off));
                        assertFalse(interaction(state, hit, Hand.MAIN_HAND, true, main, off));
                    }
                }
            }
        }
    }

    @Test void allFourOpenLeavesAreSelectableWithoutExtendingTheCollisionBox() {
        var rack = Oikos.WINE_RACKS.get("oak_wine_rack");
        for (var front : Direction.Type.HORIZONTAL) for (var side : List.of(front.rotateYClockwise(), front.rotateYCounterclockwise())) {
            var state = rack.getDefaultState().with(FACING,front).with(OPEN,true);
            var wall = new Wall();
            wall.cells.put(START,state);
            for (var joined : List.of(false,true)) {
                if (joined) wall.cells.put(START.offset(side),state);
                var outline = state.getOutlineShape(wall, START);
                assertSame(outline, state.getOutlineShape(wall, START));
                for (var rear : List.of(false,true)) {
                    // Look across the open rack at the side of the glass, never through the case.
                    var eye = Vec3d.ofCenter(START).offset(front, rear ? -.75 : .25);
                    var end = eye.offset(side, .7);
                    var vanilla = rear ? BlockHitResult.createMissed(end, side, BlockPos.ofFloored(end))
                            : outline.raycast(eye, end, START);
                    assertNotNull(vanilla);
                    var hit = DoorTargeting.pick(wall, eye, vanilla, null);
                    assertEquals(HitResult.Type.BLOCK, hit.getType());
                    assertEquals(START, hit.getBlockPos());
                    assertEquals(side.getOpposite(), hit.getSide());
                    assertEquals((31-(joined ? .75 : 2.4))/64, eye.distanceTo(hit.getPos()), .000001);
                    assertSame(hit, DoorTargeting.interactionHit(wall, hit));
                    assertTrue(interaction(state, hit, Hand.MAIN_HAND, false, new ItemStack(rack), ItemStack.EMPTY));
                    assertNull(state.getCollisionShape(wall, START).raycast(eye, end, START));
                }
            }
        }
    }

    @Test void extendingAnOpenLitRunInheritsBothSettingsOnlyInItsOwnPlane() {
        for (var rack : Oikos.WINE_RACKS.values()) for (var front : Direction.Type.HORIZONTAL) {
            var closed = rack.getDefaultState().with(FACING, front);
            var open = closed.with(OPEN, true).with(LIT, true);
            for (var side : Direction.values()) {
                var wall = new Wall();
                var support = START.offset(side.getOpposite());
                wall.cells.put(support, open);
                boolean inPlane = side.getAxis() != front.getAxis();
                assertSame(inPlane ? open : closed, rack.placement(wall, START, side, front));
                if (inPlane) assertSame(open, rack.placement(wall, START, side, front.getOpposite()));
                // Placing against a wall still finds the matching run beside it.
                assertSame(inPlane ? open : closed, rack.placement(wall, START, front, front));
                wall.cells.put(support, open.with(FACING, front.getOpposite()));
                assertSame(closed, rack.placement(wall, START, front, front));
                for (var other : Oikos.WINE_RACKS.values()) if (rack != other) {
                    wall.cells.put(support, other.getDefaultState().with(FACING,front).with(OPEN,true).with(LIT,true));
                    assertSame(closed, rack.placement(wall, START, side, front));
                }
            }
        }
    }

    @Test void aDebugEditOnlySynchronisesTheChosenControl() {
        var rack = Oikos.WINE_RACKS.get("oak_wine_rack");
        var wall = new Wall();
        var base = rack.getDefaultState();
        var light = base.with(LIT, true);
        var open = base.with(OPEN, true);
        wall.cells.put(START, base);
        wall.cells.put(START.up(), open);
        wall.cells.put(START.east(), light);
        var properties = rack.getStateManager().getProperties();
        assertTrue(DebugStickProperties.visible(properties, base, wall, START).contains(LIT));
        assertTrue(rack.edit(wall, START, light));
        assertSame(light, wall.state(START));
        assertSame(light.with(OPEN, true), wall.state(START.up()));
        assertSame(light, wall.state(START.east()));
        assertEquals(2, wall.writes);
        wall.cells.put(START.east(), base);
        assertTrue(rack.edit(wall, START, light.with(OPEN, true)));
        assertSame(open, wall.state(START.east()));
        assertSame(open.with(LIT, true), wall.state(START));
        assertTrue(rack.edit(wall, START, open));
        for (var state : wall.cells.values()) assertSame(open, state);
    }

    @Test void irregularClustersCrossChunkEdgesButStopAtOppositeFacingsOtherWoodsAndAir() {
        var oak = Oikos.WINE_RACKS.get("oak_wine_rack");
        for (var front : Direction.Type.HORIZONTAL) {
            var side = front.rotateYClockwise();
            var wall = new Wall();
            var closed = oak.getDefaultState().with(FACING, front);
            var open = closed.with(OPEN, true);
            var corner = START.up(2).offset(side);
            var run = List.of(START, START.up(), START.up(2), corner, corner.offset(side), corner.offset(side).down());
            for (var pos : run) wall.cells.put(pos, closed);
            wall.cells.put(corner, open);
            var untouched = Map.of(
                    START.offset(side), closed.with(FACING, front.getOpposite()),
                    START.offset(front), closed, START.offset(front.getOpposite()), closed,
                    START.up(3), Oikos.WINE_RACKS.get("ebony_wine_rack").getDefaultState().with(FACING, front),
                    START.down().offset(side.getOpposite()), closed);
            wall.cells.putAll(untouched);
            assertTrue(oak.edit(wall, START, open));
            assertEquals(run.size() - 1, wall.writes);
            for (var pos : run) assertSame(open, wall.state(pos));
            assertTrue(oak.edit(wall, corner, closed));
            for (var pos : run) assertSame(closed, wall.state(pos));
            untouched.forEach((pos, state) -> assertSame(state, wall.state(pos)));
        }
    }

    @Test void debugStickTurnsColumnsAndFlipsWiderRunsWithoutChangingGlazing() {
        var rack = Oikos.WINE_RACKS.get("walnut_wine_rack");
        var base = rack.getDefaultState();
        var wall = new Wall();
        wall.cells.put(START, base);
        wall.cells.put(START.up(), base.with(OPEN, true));
        var east = base.with(FACING, Direction.EAST);
        wall.occupant = new Box(START.up());
        assertFalse(rack.edit(wall, START, east));
        assertEquals(0, wall.writes);
        wall.occupant = null;
        assertTrue(rack.edit(wall, START, east));
        assertSame(east.with(OPEN, true), wall.state(START.up()));
        wall.cells.put(START.north(), east);
        assertTrue(rack.edit(wall, START, base));
        var west = base.with(FACING, Direction.WEST);
        assertSame(west, wall.state(START));
        assertSame(west, wall.state(START.north()));
        assertSame(west.with(OPEN, true), wall.state(START.up()));
    }

    @Test void unavailableEdgesOrDeniedCellsAbortAndFailedWritesUndoOnlyOurChanges() {
        var rack = Oikos.WINE_RACKS.get("ebony_wine_rack");
        var closed = rack.getDefaultState();
        var open = closed.with(OPEN, true);
        var wall = new Wall();
        for (int i = 0; i < 4; i++) wall.cells.put(START.east(i), closed);
        var initial = Map.copyOf(wall.cells);
        wall.unloaded = START.east(4);
        assertFalse(rack.edit(wall, START, open));
        wall.unloaded = null;
        wall.denied = START.east(3);
        assertFalse(rack.edit(wall, START, open));
        assertEquals(0, wall.writes);
        wall.denied = null;
        wall.refused = START.east(3);
        assertFalse(rack.edit(wall, START, open));
        assertEquals(initial, wall.cells);
        wall.replaced = START.east();
        assertFalse(rack.edit(wall, START, open));
        assertSame(Blocks.STONE, wall.state(wall.replaced).getBlock());
        assertSame(closed, wall.state(START));
        assertSame(closed, wall.state(START.east(2)));
    }
}
