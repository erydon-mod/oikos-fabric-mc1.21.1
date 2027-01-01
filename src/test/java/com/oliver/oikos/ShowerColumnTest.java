package com.oliver.oikos;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.oliver.oikos.BathroomBlock.*;
import static net.minecraft.block.HorizontalFacingBlock.FACING;
import static org.junit.jupiter.api.Assertions.*;

class ShowerColumnTest {
    private static final BlockPos ORIGIN = new BlockPos(15, 63, 15);

    @BeforeAll
    static void register() {
        BookshelfBlockTest.registerFurniture();
    }

    private static final class Room implements Access, BlockView {
        final Map<BlockPos, BlockState> cells = new HashMap<>();
        BlockPos unloaded, blocked, denied, refused;
        int published;

        public int getBottomY() { return -64; }
        public int getHeight() { return 384; }
        public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        public FluidState getFluidState(BlockPos pos) { return state(pos).getFluidState(); }
        public BlockState getBlockState(BlockPos pos) { return state(pos); }

        public BlockState state(BlockPos pos) {
            return pos.equals(unloaded) ? null : cells.getOrDefault(pos, Blocks.AIR.getDefaultState());
        }

        public boolean mayModify(BlockPos pos) { return !pos.equals(denied) && pos.getY() < 320; }
        public boolean clear(BlockPos pos, BlockState target) { return !pos.equals(blocked); }
        public boolean set(BlockPos pos, BlockState target) { throw new AssertionError("Unstaged edit"); }

        public boolean stage(BlockPos pos, BlockState target) {
            if (pos.equals(refused)) return false;
            if (target.isAir()) cells.remove(pos);
            else cells.put(pos, target);
            return true;
        }

        public void publish(BlockPos pos, BlockState before) {
            published++;
            for (var at : List.of(pos.down(), pos, pos.up())) {
                var state = state(at);
                if (state == null || !state.contains(MIDDLE)) continue;
                for (var side : List.of(Direction.DOWN, Direction.UP)) {
                    var next = at.offset(side);
                    assertSame(state, state.getStateForNeighborUpdate(side, state(next), null, at, next),
                            "Partial shower published at " + at);
                }
            }
        }

        boolean place(BlockPos at, BlockState item) {
            var block = (BathroomBlock) item.getBlock();
            var placed = block.placement(this, at, item.get(FACING));
            return placed != null && assemble(this, at, placed, true);
        }

        // Replay neighbour replacement after mining a single block. Count
        // every cell eligible for a shower drop, including detached ones.
        int mine(BlockPos at) {
            var pending = new ArrayDeque<BlockPos>();
            pending.add(at);
            int items = ownsItem(cells.remove(at)) ? 1 : 0;
            while (!pending.isEmpty()) {
                var changed = pending.remove();
                for (var side : Direction.values()) {
                    var next = changed.offset(side);
                    var old = state(next);
                    if (!old.contains(MIDDLE)) continue;
                    var after = old.getStateForNeighborUpdate(side.getOpposite(), state(changed), null, next, changed);
                    if (old == after) continue;
                    if (after.isAir() && ownsItem(old)) items++;
                    assertTrue(stage(next, after));
                    pending.add(next);
                }
            }
            return items;
        }

        private static boolean ownsItem(BlockState state) {
            return !state.get(SECONDARY) || state.get(EXTENSION);
        }

        void check(BlockPos at, BlockState tray, int height) {
            for (int y = 0; y < height; y++) {
                var layer = state(at.up(y));
                assertSame(tray.with(SECONDARY, y > 0).with(MIDDLE, y > 0 && y < height - 1)
                        .with(EXTENSION, y > 1), layer);
                assertEquals(at, ShowerColumn.floor(this, at.up(y), layer));
                assertEquals(at.up(height - 1), ShowerColumn.top(this, at.up(y), layer));
            }
            assertTrue(state(at.up(height)).isAir());
        }
    }

    private static BlockState tray() {
        return Oikos.BATHROOMS.stream().filter(block -> block.fixture() == Fixture.SHOWER).findFirst()
                .orElseThrow().getDefaultState();
    }

    @Test
    void onePlacementAddsOneLayerOnlyToItsOwnColumnAndOneBreakRestoresThePreviousHead() {
        for (var block : Oikos.BATHROOMS) {
            if (block.fixture() != Fixture.SHOWER) continue;
            for (var front : Direction.Type.HORIZONTAL) {
                var room = new Room();
                var left = front.rotateYClockwise();
                var next = ORIGIN.offset(left);
                var dry = block.getDefaultState().with(FACING, front);
                var turned = dry.with(FACING, front.getOpposite());
                assertTrue(room.place(ORIGIN, dry));
                assertTrue(room.place(ORIGIN.up(2), turned));
                assertTrue(room.place(ORIGIN.up(3), turned));
                assertTrue(room.place(next, turned));
                room.check(ORIGIN, dry, 4);
                room.check(next, dry, 2);
                for (int y = 0; y < 2; y++) {
                    assertEquals(LEFT, joins(room, ORIGIN.up(y), room.state(ORIGIN.up(y))));
                    assertEquals(RIGHT, joins(room, next.up(y), room.state(next.up(y))));
                }
                assertEquals(0, joins(room, ORIGIN.up(2), room.state(ORIGIN.up(2))));
                assertTrue(room.place(next.up(2), turned));
                assertEquals(LEFT, joins(room, ORIGIN.up(2), room.state(ORIGIN.up(2))));
                assertEquals(RIGHT, joins(room, next.up(2), room.state(next.up(2))));
                var middle = ORIGIN.up(2);
                var state = room.state(middle);
                assertSame(state, NbtHelper.toBlockState(Registries.BLOCK.getReadOnlyWrapper(),
                        NbtHelper.fromBlockState(state)));
                for (var flag : List.of(MIDDLE, EXTENSION, OPEN_BACK)) assertFalse(toggle(room, middle, state, flag));
                assertTrue(toggle(room, middle, state, ON));
                room.check(ORIGIN, dry.cycle(ON), 4);
                room.check(next, dry.cycle(ON), 3);
                assertTrue(toggle(room, next.up(2), room.state(next.up(2)), ON));
                assertEquals(1, room.mine(ORIGIN.up(3)));
                room.check(ORIGIN, dry, 3);
                assertEquals(1, room.mine(ORIGIN.up(2)));
                room.check(ORIGIN, dry, 2);
                assertEquals(1, room.mine(ORIGIN.up()));
                assertTrue(room.state(ORIGIN).isAir());
                room.check(next, dry, 3);
            }
        }
    }

    @Test
    void theTrayControlsTheFullRearOpeningWhenNeighbourHeightsDiffer() {
        var room = new Room();
        var dry = tray();
        var back = ORIGIN.offset(dry.get(FACING).getOpposite());
        assertTrue(room.place(ORIGIN, dry));
        assertTrue(room.place(ORIGIN.up(2), dry));
        assertTrue(room.place(ORIGIN.up(3), dry));
        assertTrue(room.place(back, dry));
        room.check(ORIGIN, dry.with(OPEN_BACK, true), 4);
        assertEquals(BACK, joins(room, ORIGIN.up(3), room.state(ORIGIN.up(3))));
        assertTrue(toggle(room, back, room.state(back), ON));
        room.check(ORIGIN, dry.with(OPEN_BACK, true).cycle(ON), 4);
        room.check(back, dry.cycle(ON), 2);
        assertEquals(1, room.mine(back));
        room.check(ORIGIN, dry.cycle(ON), 4);
        assertEquals(0, joins(room, ORIGIN.up(3), room.state(ORIGIN.up(3))));
    }

    @Test
    void oldTallColumnsCanBeShortenedWithoutTurningOldFreePanelsIntoExtraItems() {
        var room = new Room();
        var dry = tray();
        var top = dry.with(SECONDARY, true);
        room.cells.put(ORIGIN, dry);
        room.cells.put(ORIGIN.up(), top.with(MIDDLE, true));
        room.cells.put(ORIGIN.up(2), top.with(MIDDLE, true));
        room.cells.put(ORIGIN.up(3), top);
        assertTrue(room.place(ORIGIN.up(4), dry));
        assertTrue(toggle(room, ORIGIN.up(3), room.state(ORIGIN.up(3)), ON));
        assertEquals(1, room.mine(ORIGIN.up(4)));
        assertSame(top.cycle(ON), room.state(ORIGIN.up(3)));
        assertEquals(0, room.mine(ORIGIN.up(3)));
        assertEquals(0, room.mine(ORIGIN.up(2)));
        room.check(ORIGIN, dry.cycle(ON), 2);
        assertEquals(1, room.mine(ORIGIN));
        assertTrue(room.cells.isEmpty());
    }

    @Test
    void miningOrCreativeRemovalOnlyDetachesTheUnsupportedPieces() {
        for (int cut = 0; cut < 5; cut++) {
            for (boolean creative : List.of(false, true)) {
                var room = new Room();
                assertTrue(room.place(ORIGIN, tray()));
                for (int y = 2; y < 5; y++) assertTrue(room.place(ORIGIN.up(y), tray()));
                var pos = ORIGIN.up(cut);
                if (creative) ShowerColumn.creativeBreak(room, pos, room.state(pos));
                else assertEquals(cut <= 1 ? 4 : 5 - cut, room.mine(pos));
                int remaining = cut < 2 ? 0 : cut;
                assertEquals(remaining, room.cells.size());
                room.check(ORIGIN, tray(), remaining);
            }
        }
    }

    @Test
    void anInteriorTopCanBeTargetedWithoutBecomingACeiling() {
        var room = new Room();
        var dry = tray();
        assertTrue(room.place(ORIGIN, dry));
        for (var side : Direction.Type.HORIZONTAL) assertTrue(room.place(ORIGIN.offset(side), dry));
        var pos = ORIGIN.up();
        var head = room.state(pos);
        assertTrue(head.getCollisionShape(room, pos).isEmpty());
        assertFalse(head.getOutlineShape(room, pos).isEmpty());
        assertTrue(room.place(pos.up(), dry));
        assertEquals(1, room.mine(pos.up()));
        assertFalse(room.state(pos).get(MIDDLE));
    }

    @Test
    void failuresNeverLeavePartialExtensionsOrPublishRolledBackChanges() {
        var room = new Room();
        room.place(ORIGIN, tray());
        int notifications = room.published;
        var before = Map.copyOf(room.cells);
        var above = ORIGIN.up(2);
        room.denied = ORIGIN.up();
        assertFalse(room.place(above, tray()));
        room.denied = above;
        assertFalse(room.place(above, tray()));
        room.denied = null;
        room.unloaded = above;
        assertFalse(room.place(above, tray()));
        room.unloaded = null;
        room.blocked = above;
        assertFalse(room.place(above, tray()));
        room.blocked = null;
        room.cells.put(above, Blocks.STONE.getDefaultState());
        assertFalse(room.place(above, tray()));
        room.cells.remove(above);
        room.refused = ORIGIN.up();
        assertFalse(room.place(above, tray()));
        assertEquals(before, room.cells);
        assertEquals(notifications, room.published);
        room.refused = null;
        assertTrue(room.place(above, tray()));
        var raised = Map.copyOf(room.cells);
        room.refused = above;
        assertFalse(toggle(room, above, room.state(above), ON));
        assertEquals(raised, room.cells);
        var high = new BlockPos(5, 318, 5);
        room.place(high, tray());
        assertFalse(room.place(high.up(2), tray()));
        room.check(high, tray(), 2);
    }
}
