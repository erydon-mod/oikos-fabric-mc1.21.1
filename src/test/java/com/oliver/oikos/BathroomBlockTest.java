package com.oliver.oikos;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.item.BlockItem;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Identifier;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.EmptyBlockView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.oliver.oikos.BathroomBlock.Fixture.*;
import static com.oliver.oikos.BathroomBlock.*;
import static net.minecraft.block.HorizontalFacingBlock.FACING;
import static org.junit.jupiter.api.Assertions.*;

class BathroomBlockTest {
    @BeforeAll
    static void register() {
        BookshelfBlockTest.registerFurniture();
    }

    @Test
    void everySuiteIncludesOneResizableSinkAndStartsOff() {
        assertEquals(15, Oikos.BATHROOMS.size());
        for (String style : List.of("modern", "georgian", "gothic")) {
            for (String piece : List.of("shower_cubicle", "bath", "sink", "toilet", "bidet")) {
                var id = Identifier.of("oikos", style + "_" + piece);
                var block = assertInstanceOf(BathroomBlock.class, Registries.BLOCK.get(id));
                assertEquals(id.getPath(), block.path());
                assertTrue(Oikos.BATHROOMS.contains(block));
                var item = assertInstanceOf(BlockItem.class, Registries.ITEM.get(id));
                assertSame(block, item.getBlock());
                boolean paired = block.fixture() == SHOWER || block.fixture() == BATH;
                boolean sink = block.fixture() == SINK;
                assertEquals(paired || sink, item instanceof PairItem);
                boolean georgianBath = block.path().equals("georgian_bath");
                var state = block.getDefaultState();
                assertFalse(state.get(ON));
                assertEquals(paired, isPaired(state));
                assertEquals(paired, state.contains(SECONDARY));
                if (paired) assertFalse(state.get(SECONDARY));
                assertEquals(sink, state.contains(PEDESTAL));
                assertEquals(sink, state.contains(LARGE));
                if (sink) {
                    assertTrue(state.get(PEDESTAL));
                    assertFalse(state.get(LARGE));
                    assertFalse(isPaired(state.with(LARGE, true)));
                    assertEquals(Offset.CENTRE, state.get(OFFSET));
                }
                assertEquals(georgianBath, state.contains(BRONZE));
                if (georgianBath) assertFalse(state.get(BRONZE));
                assertEquals(sink ? 96 : block.fixture() == SHOWER ? 128 : georgianBath ? 32 : paired ? 16 : 8, block.getStateManager().getStates().size());
            }
        }
    }

    @Test
    void partnersSurviveRotationMirroringAndUpdates() {
        var pos = new BlockPos(15, 63, -16);
        var air = Blocks.AIR.getDefaultState();
        for (var block : Oikos.BATHROOMS) {
            for (var state : block.getStateManager().getStates()) {
                Direction front = state.get(FACING);
                for (var rotation : BlockRotation.values()) {
                    assertSame(state.with(FACING, rotation.rotate(front)), state.rotate(rotation));
                }
                for (var mirror : BlockMirror.values()) {
                    assertEquals(mirror.apply(front), state.mirror(mirror).get(FACING));
                    if (isPaired(state)) {
                        assertEquals(mirror.apply(partnerSide(state)), partnerSide(state.mirror(mirror)));
                    }
                    assertSame(state, state.mirror(mirror).mirror(mirror));
                }
                if (!isPaired(state) || state.contains(MIDDLE) && (state.get(MIDDLE) || state.get(EXTENSION))) continue;
                Direction primaryToSecondary = switch (block.fixture()) {
                    case SHOWER -> Direction.UP;
                    default -> front.getOpposite();
                };
                Direction side = state.get(SECONDARY) ? primaryToSecondary.getOpposite() : primaryToSecondary;
                assertEquals(side, BathroomBlock.partnerSide(state));
                var other = pos.offset(side);
                var mate = state.cycle(SECONDARY);
                assertSame(state, state.getStateForNeighborUpdate(side, mate, null, pos, other));
                for (var property : List.of(ON, BRONZE, PEDESTAL)) {
                    if (mate.contains(property)) {
                        assertSame(state.cycle(property), state.getStateForNeighborUpdate(
                                side, mate.cycle(property), null, pos, other));
                    }
                }
                assertSame(air, state.getStateForNeighborUpdate(side, air, null, pos, other));
                assertSame(air, state.getStateForNeighborUpdate(side, state, null, pos, other));
                assertSame(air, state.getStateForNeighborUpdate(side, mate.rotate(BlockRotation.CLOCKWISE_90),
                        null, pos, other));
                Direction outside = side.getOpposite();
                assertSame(state, state.getStateForNeighborUpdate(outside, mate.cycle(ON), null, pos, pos.offset(outside)));
            }
        }
    }

    @Test
    void standInTheCubicleAndBathAndTargetTheFittingsInEveryDirection() {
        for (var block : Oikos.BATHROOMS) {
            for (var state : block.getStateManager().getStates()) {
                var collision = state.getCollisionShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
                if (state.contains(MIDDLE) && state.get(SECONDARY) && state.get(OPEN_BACK)) {
                    assertFalse(contains(state, 32, 32, 62));
                    assertFalse(contains(state, 32, 59, 30));
                    continue;
                }
                assertFalse(collision.isEmpty());
                var bounds = block.fixture() == SINK ? VoxelShapes.cuboid(-.75, 0, -.75, 1.75, 76 / 64., 1.75)
                        : VoxelShapes.cuboid(0, 0, 0, 1, 1.5, 1);
                assertFalse(VoxelShapes.matchesAnywhere(collision, bounds,
                        BooleanBiFunction.ONLY_FIRST));
                assertFalse(state.isOpaque());
                assertFalse(state.hasBlockEntity());
                assertTrue(state.getFluidState().isEmpty());
                switch (block.fixture()) {
                    case SHOWER -> {
                        boolean upper = state.get(SECONDARY);
                        // A 0.6 x 1.8 player walks from the front over the 5/64 sill.
                        var front = state.get(FACING);
                        double feet = 5.0 / 64 - (upper ? 1 : 0);
                        var swept = new Box(.2, feet, .2, .8, feet + 1.8, .8)
                                .stretch(front.getOffsetX(), 0, front.getOffsetZ());
                        assertFalse(collision.getBoundingBoxes().stream().anyMatch(swept::intersects), block::path);
                        assertEquals(!state.get(MIDDLE), contains(state, 32, upper ? 59 : 2, 32));
                        assertTrue(contains(state, 32, 32, 62));
                    }
                    case BATH -> {
                        assertTrue(contains(state, 32, 10, 32));
                        assertTrue(contains(state, 5, 37, 32));
                        assertFalse(contains(state, 32, 12, 32));
                        assertTrue(contains(state, 32, 30, state.get(SECONDARY) ? 60 : 4));
                        assertFalse(contains(state, 32, 30, state.get(SECONDARY) ? 1 : 63));
                        assertEquals(state.get(SECONDARY), contains(state, 32, 50, 45));
                    }
                    case SINK -> {
                        boolean large = state.get(LARGE);
                        int tap = 32 + offsetUnits(state);
                        int offset = state.get(PEDESTAL) ? 0 : COUNTER_DROP;
                        assertEquals((76 - offset) / 64., collision.getBoundingBox().maxY);
                        assertTrue(contains(state, tap, 73 - offset, 45));
                        assertTrue(contains(state, tap, 50 - offset, 45));
                        assertEquals(state.get(PEDESTAL), contains(state, tap, 31, 39));
                        assertEquals(large ? 96. / 64 : 56. / 64,
                                state.get(FACING).getAxis() == Direction.Axis.Z
                                        ? collision.getBoundingBox().getLengthX() : collision.getBoundingBox().getLengthZ());
                    }
                    case TOILET -> {
                        assertEquals(86 / 64., collision.getBoundingBox().maxY);
                        assertTrue(contains(state, 32, 85.5, 53));
                        assertEquals(state.get(ON), contains(state, 32, 81, 43));
                        assertNotEquals(state.get(ON), contains(state, 32, 54, 20));
                    }
                    case BIDET -> {
                        assertEquals(1, collision.getBoundingBox().maxY);
                        assertTrue(contains(state, 32, 61, 44));
                        assertFalse(contains(state, 32, 60, 20));
                    }
                }
            }
        }
    }

    private static final class Room implements BlockView, Access {
        final Map<BlockPos, BlockState> cells = new HashMap<>();
        BlockPos unloaded, protectedCell, blocked, refuse;
        int notifications;

        public int getBottomY() { return -64; }
        public int getHeight() { return 384; }
        public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        public BlockState getBlockState(BlockPos pos) { return cells.getOrDefault(pos, Blocks.AIR.getDefaultState()); }
        public BlockState state(BlockPos pos) { return pos.equals(unloaded) ? null : getBlockState(pos); }
        public boolean mayModify(BlockPos pos) { return !pos.equals(protectedCell); }
        public boolean clear(BlockPos pos, BlockState target) {
            return !pos.equals(blocked) && headroom(this, pos, target);
        }

        public boolean stage(BlockPos pos, BlockState target) {
            if (pos.equals(refuse)) return false;
            cells.put(pos, target);
            return true;
        }

        public void publish(BlockPos pos, BlockState before) {
            var current = state(pos);
            if (isPaired(current)) assertSame(current.cycle(SECONDARY), state(pos.offset(partnerSide(current))));
            notifications++;
        }

        public boolean set(BlockPos pos, BlockState target) {
            if (!stage(pos, target)) return false;
            if (isPaired(target)) {
                Direction side = partnerSide(target);
                BlockPos other = pos.offset(side);
                cells.put(other, getBlockState(other).getStateForNeighborUpdate(side.getOpposite(), target,
                        null, other, pos));
            }
            return true;
        }

        void put(BlockPos pos, BlockState state) {
            cells.put(pos, state);
            if (isPaired(state)) cells.put(pos.offset(partnerSide(state)), state.cycle(SECONDARY));
        }

        boolean toggle(BlockPos pos, BooleanProperty property) {
            return BathroomBlock.toggle(this, pos, state(pos), property);
        }
    }

    @Test
    void placementsPublishOnlyCompletePairsAndRestoreReplacedCellsOnRefusal() {
        var pos = new BlockPos(15, 64, 15);
        for (var block : Oikos.BATHROOMS) {
            if (!isPaired(block.getDefaultState())) continue;
            for (var front : Direction.Type.HORIZONTAL) {
                var room = new Room();
                var state = block.placement(room, pos, front);
                var mate = state.cycle(SECONDARY);
                var other = pos.offset(partnerSide(state));
                room.cells.put(pos, Blocks.SHORT_GRASS.getDefaultState());
                room.cells.put(other, Blocks.WATER.getDefaultState());
                var before = Map.copyOf(room.cells);
                room.unloaded = other;
                assertFalse(assemble(room, pos, state, true));
                room.unloaded = null;
                room.protectedCell = other;
                assertFalse(assemble(room, pos, state, true));
                room.protectedCell = null;
                room.refuse = other;
                assertFalse(assemble(room, pos, state, true));
                room.refuse = null;
                assertFalse(assemble(room, pos, mate, true));
                assertEquals(before, room.cells);
                assertEquals(0, room.notifications);
                assertTrue(assemble(room, pos, state, true));
                assertEquals(2, room.notifications);
                assertSame(state, room.state(pos));
                assertSame(mate, room.state(other));
                assertFalse(room.toggle(pos, SECONDARY));
                assertFalse(room.toggle(other, SECONDARY));
                assertNull(plan(room, pos, state.cycle(ON), ON));
            }
        }
    }

    @Test
    void refusedBridgeRestoresNewAndExistingSections() {
        var block = (BathroomBlock) Registries.BLOCK.get(Identifier.of("oikos", "georgian_bath"));
        var room = new Room();
        var pos = new BlockPos(15, 64, 15);
        var dry = block.getDefaultState();
        var wet = dry.cycle(ON).cycle(BRONZE);
        room.put(pos.east(), wet);
        room.put(pos.west(), dry);
        room.put(pos.west(2), dry);
        room.cells.put(pos, Blocks.SHORT_GRASS.getDefaultState());
        room.cells.put(pos.south(), Blocks.WATER.getDefaultState());
        var before = Map.copyOf(room.cells);
        assertSame(wet, block.placement(room, pos, Direction.NORTH));
        room.refuse = pos.west(2);
        assertFalse(assemble(room, pos, wet, true));
        assertEquals(before, room.cells);
        assertEquals(0, room.notifications);
        room.refuse = null;
        assertTrue(assemble(room, pos, wet, true));
        assertEquals(2, room.notifications);
        assertTrue(room.cells.values().stream().allMatch(s -> s.get(BRONZE) && s.get(ON)));
    }

    @Test
    void sinksRestOnEitherKindOfCounterAndNeverWriteIntoTheOverhang() {
        var pos = BlockPos.ORIGIN;
        for (var block : Oikos.BATHROOMS) {
            if (!block.getDefaultState().contains(PEDESTAL)) continue;
            for (var front : Direction.Type.HORIZONTAL) {
                var room = new Room();
                var floor = block.placement(room, pos, front);
                assertTrue(floor.get(PEDESTAL));
                var counter = floor.cycle(PEDESTAL);
                for (var support : List.of(Oikos.TABLES.get(0), Oikos.CABINETS.get(0))) {
                    room.cells.put(pos.down(), support.getDefaultState());
                    assertSame(counter, block.placement(room, pos, front));
                }
                for (var offset : Offset.values()) {
                    var owner = counter.with(OFFSET, offset);
                    for (var direction : Direction.values()) room.put(pos.offset(direction), Blocks.STONE.getDefaultState());
                    room.put(pos, owner);
                    var before = Map.copyOf(room.cells);
                    room.protectedCell = pos;
                    assertFalse(room.toggle(pos, LARGE));
                    room.protectedCell = pos.offset(front.rotateYCounterclockwise());
                    room.unloaded = pos.offset(front.rotateYClockwise());
                    assertTrue(room.toggle(pos, LARGE));
                    assertTrue(room.toggle(pos, ON));
                    assertTrue(room.toggle(pos, PEDESTAL));
                    assertSame(owner.cycle(LARGE).cycle(ON).cycle(PEDESTAL), room.state(pos));
                    assertTrue(room.toggle(pos, LARGE));
                    assertTrue(room.toggle(pos, ON));
                    assertTrue(room.toggle(pos, PEDESTAL));
                    assertEquals(before, room.cells);
                    var mirrored = owner.mirror(BlockMirror.LEFT_RIGHT);
                    assertEquals(-offsetUnits(owner), offsetUnits(mirrored));
                    assertEquals(offsetUnits(owner), offsetUnits(owner.rotate(BlockRotation.CLOCKWISE_90)));
                }
            }
        }
    }

    @Test
    void toiletsNeedHeadroomButSinkOverhangsAndBidetsDoNot() {
        var pos = BlockPos.ORIGIN;
        for (var block : Oikos.BATHROOMS) {
            if (block.fixture() != SINK && block.fixture() != TOILET && block.fixture() != BIDET) continue;
            var room = new Room();
            room.put(pos.up(), Blocks.STONE.getDefaultState());
            assertEquals(block.fixture() == TOILET, block.placement(room, pos, Direction.NORTH) == null);
        }
    }

    @Test
    void showersOpenAllSixteenCombinationsOfSidesAndKeepFittingsOnlyAtTheRear() {
        var pos = new BlockPos(15, 63, 15);
        for (var block : Oikos.BATHROOMS) {
            if (block.fixture() != SHOWER) continue;
            for (var facing : Direction.Type.HORIZONTAL) {
                var lower = block.getDefaultState().with(FACING, facing);
                var upper = lower.cycle(SECONDARY);
                for (int mask = 0; mask < 16; mask++) {
                    var room = new Room();
                    room.put(pos, lower);
                    if ((mask & LEFT) != 0) room.put(pos.offset(facing.rotateYClockwise()), lower);
                    if ((mask & RIGHT) != 0) room.put(pos.offset(facing.rotateYCounterclockwise()), lower);
                    if ((mask & FRONT) != 0) room.put(pos.offset(facing), lower);
                    if ((mask & BACK) != 0) room.put(pos.offset(facing.getOpposite()), lower);
                    for (var at : List.of(pos, pos.up())) {
                        var state = room.state(at);
                        assertEquals(mask, joins(room, at, state));
                        assertEquals((mask & LEFT) == 0, contains(state, room, at, 1, 30, 32));
                        assertEquals((mask & RIGHT) == 0, contains(state, room, at, 63, 30, 32));
                        assertEquals((mask & BACK) == 0, contains(state, room, at, 32, 30, 63));
                        assertFalse(contains(state, room, at, 32, 30, 1));
                    }
                    assertTrue(contains(lower, room, pos, 32, 2, 63));
                    assertEquals((mask & FRONT) == 0, contains(lower, room, pos, 32, 4.5, 2));
                    assertEquals((mask & BACK) == 0, contains(lower, room, pos, 32, 62, 54));
                    assertEquals((mask & BACK) == 0, contains(upper, room, pos.up(), 32, 59, 31));
                    if (mask == 15) assertTrue(upper.getCollisionShape(room, pos.up()).isEmpty());
                }
            }
        }
    }

    @Test
    void wetShowerBridgesTraverseCornersLoopsAndBranchesFromEitherHeight() {
        var pos = new BlockPos(15, 63, 15);
        var end = pos.east(2);
        var block = (BathroomBlock) Registries.BLOCK.get(Identifier.of("oikos", "gothic_shower_cubicle"));
        var dry = block.getDefaultState();
        var wet = dry.cycle(ON);
        var room = new Room();
        var wing = List.of(pos.south(), pos.south().east(), pos.east(), end);
        for (var at : wing) room.put(at, dry);
        room.put(pos.north(), wet);
        var opposite = wet.rotate(BlockRotation.CLOCKWISE_180);
        room.put(pos.west(), opposite);
        room.protectedCell = end.up();
        assertNull(block.placement(room, pos, Direction.NORTH));
        room.protectedCell = null;
        room.unloaded = end.east();
        assertNull(block.placement(room, pos, Direction.NORTH));
        room.unloaded = null;
        var joined = wet.with(OPEN_BACK, true);
        assertSame(joined, block.placement(room, pos, Direction.NORTH));
        room.refuse = end;
        assertFalse(assemble(room, pos, joined, true));
        assertTrue(room.state(pos).isAir());
        assertTrue(room.state(pos.up()).isAir());
        for (var at : wing) {
            assertSame(dry, room.state(at));
            assertSame(dry.cycle(SECONDARY), room.state(at.up()));
        }
        room.refuse = null;
        assertTrue(assemble(room, pos, joined, true));
        for (var at : wing) assertSame(wet.with(OPEN_BACK, at.equals(pos.east())), room.state(at));
        assertEquals(12, plan(room, end.up(), room.state(end.up()), ON).size());
        room.protectedCell = pos.north();
        assertFalse(room.toggle(end.up(), ON));
        room.protectedCell = null;
        assertTrue(room.toggle(end.up(), ON));
        assertSame(dry.with(OPEN_BACK, true), room.state(pos.north()));
        assertSame(dry.with(OPEN_BACK, true), room.state(pos));
        assertSame(opposite, room.state(pos.west()));
        for (var at : wing) assertSame(dry.cycle(SECONDARY).with(OPEN_BACK, at.equals(pos.east())), room.state(at.up()));
        room.cells.remove(end.up());
        assertFalse(room.toggle(pos, ON));
    }

    @Test
    void joinedRunsRemoveInnerWallsAndCentreTheBathTap() {
        for (var block : Oikos.BATHROOMS) {
            if (block.fixture() != BATH && block.fixture() != SHOWER) continue;
            for (var front : Direction.Type.HORIZONTAL) {
                var room = new Room();
                var primary = block.getDefaultState().with(FACING, front);
                var left = front.rotateYClockwise();
                var side = partnerSide(primary);
                var pos = new BlockPos(15, 63, 15);
                for (int i = -1; i <= 1; i++) room.put(pos.offset(left, i), primary);
                for (var base : List.of(pos, pos.offset(side))) {
                    var state = room.state(base);
                    assertEquals(LEFT | RIGHT, joins(room, base, state));
                    assertEquals(RIGHT, joins(room, base.offset(left), state));
                    assertEquals(LEFT, joins(room, base.offset(left.getOpposite()), state));
                    var shape = state.getCollisionShape(room, base);
                    var y = 21. / 64;
                    var cross = new Box(.2, y, .2, .8, y + .15, .8)
                            .stretch(left.getOffsetX(), 0, left.getOffsetZ());
                    assertFalse(shape.getBoundingBoxes().stream().anyMatch(cross::intersects));
                    int x = block.fixture() == BATH ? 5 : 2;
                    assertTrue(contains(state, room, base.offset(left), x, 22, 32));
                    assertFalse(contains(state, room, base.offset(left), 64 - x, 22, 32));
                    assertFalse(contains(state, room, base.offset(left.getOpposite()), x, 22, 32));
                    assertTrue(contains(state, room, base.offset(left.getOpposite()), 64 - x, 22, 32));
                }
                if (block.fixture() == BATH) {
                    var tap = pos.offset(side);
                    // The outlet sits at 108/64 from the front. The old tap shelf is clear.
                    assertTrue(contains(room.state(tap), room, tap, 32, 49, 44));
                    assertFalse(contains(room.state(tap), room, tap.offset(left), 32, 49, 44));
                    assertFalse(contains(room.state(tap), room, tap.offset(left), 32, 36, 49));
                    assertEquals(primary.contains(BRONZE), contains(primary, room, pos, 32, 40, 4));
                }
                room.put(pos.offset(left), primary.rotate(BlockRotation.CLOCKWISE_180));
                assertEquals(RIGHT, joins(room, pos, primary));
                room.cells.put(pos.offset(left.getOpposite()), primary.cycle(SECONDARY));
                assertEquals(0, joins(room, pos, primary));
            }
        }
    }

    @Test
    void everyBathWidthHasOneTapAndSelectableHandlesOnBothSidesOfTheCentre() {
        var start = new BlockPos(15, 63, -16);
        for (var block : Oikos.BATHROOMS) {
            if (block.fixture() != BATH) continue;
            for (var front : Direction.Type.HORIZONTAL) {
                var state = block.getDefaultState().with(FACING, front);
                var right = front.rotateYCounterclockwise();
                var room = new Room();
                for (int width = 1; width <= 37; width++) {
                    room.put(start.offset(right, width - 1), state);
                    int outlets = 0;
                    for (int i = 0; i < width; i++) {
                        var at = start.offset(right, i);
                        var tap = BathTap.at(room, at, state);
                        if (tap.outlet()) {
                            outlets++;
                            assertEquals(width, 2 * i + (tap == BathTap.CENTRE ? 1 : 2));
                        }
                        var back = at.offset(front.getOpposite());
                        assertEquals(tap, BathTap.at(room, back, room.state(back)));
                        for (int handle : new int[]{-8, 8}) {
                            int local = width * 32 + handle - i * 64;
                            if (local >= 0 && local < 64)
                                assertTrue(contains(room.state(back), room, back, local, 40, 56));
                        }
                    }
                    assertEquals(1, outlets);
                }
            }
        }
    }

    @Test
    void switchesAreAtomicAcrossChunkEdgesAndRejoinedRunsInheritTheWetBronzeFinish() {
        var block = (BathroomBlock) Registries.BLOCK.get(Identifier.of("oikos", "georgian_bath"));
        var bath = block.getDefaultState();
        var center = new BlockPos(0, 63, 15);
        var end = center.west(40);
        var room = new Room();
        for (int i = -40; i <= 40; i++) room.put(center.east(i), bath);
        var dry = Map.copyOf(room.cells);
        room.protectedCell = end.south();
        assertFalse(room.toggle(center, ON));
        room.protectedCell = null;
        room.unloaded = end.west();
        assertFalse(room.toggle(center.south(), BRONZE));
        room.unloaded = null;
        room.refuse = end;
        assertFalse(room.toggle(center, ON));
        assertEquals(dry, room.cells);
        room.refuse = null;
        assertTrue(room.toggle(center.south(), BRONZE));
        assertTrue(room.toggle(center, ON));
        assertTrue(room.cells.values().stream().allMatch(s -> s.get(BRONZE) && s.get(ON)));
        room.cells.remove(center);
        room.cells.remove(center.south());
        assertTrue(room.toggle(end.south(), ON));
        assertTrue(room.toggle(end, BRONZE));
        assertSame(bath, room.state(end));
        var wet = bath.with(ON, true).with(BRONZE, true);
        assertSame(wet, room.state(center.east()));
        room.protectedCell = end;
        assertNull(block.placement(room, center, Direction.NORTH));
        room.protectedCell = null;
        assertSame(wet, block.placement(room, center, Direction.NORTH));
        room.put(center, wet);
        assertTrue(apply(room, plan(room, center, wet, null)));
        assertTrue(room.cells.values().stream().allMatch(s -> s.get(BRONZE) && s.get(ON)));
        assertSame(wet, block.placement(room, end.west(), Direction.NORTH));
    }

    private static boolean contains(BlockState state, double x, double y, double z) {
        return contains(state, EmptyBlockView.INSTANCE, BlockPos.ORIGIN, x, y, z);
    }

    private static boolean contains(BlockState state, BlockView room, BlockPos pos, double x, double y, double z) {
        var front = state.get(FACING);
        var point = new Vec3d(.5, y / 64, .5).offset(front, (32 - z) / 64)
                .offset(front.rotateYCounterclockwise(), (x - 32) / 64);
        return state.getOutlineShape(room, pos).getBoundingBoxes()
                .stream().anyMatch(box -> box.contains(point));
    }
}
