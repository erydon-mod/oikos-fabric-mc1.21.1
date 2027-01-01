package com.oliver.oikos;

import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Property;
import net.minecraft.util.Identifier;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;

import static com.oliver.oikos.SwitchLights.*;
import static com.oliver.oikos.BlindBlock.POSITION;
import static com.oliver.oikos.BlindBlock.Position.*;
import static net.minecraft.state.property.Properties.HORIZONTAL_FACING;
import static net.minecraft.state.property.Properties.LAYERS;
import static net.minecraft.state.property.Properties.LIT;
import static org.junit.jupiter.api.Assertions.*;

class SwitchLightsTest {
    private static final BlockPos A = new BlockPos(-24, 20, 14), B = A.east(3), C = B.east(3);
    private static final BooleanProperty FRAME = BooleanProperty.of("frame");
    private static final IntProperty OFFSET = IntProperty.of("offset_y", 0, 1);
    private static final BooleanProperty BRIGHTNESS = BooleanProperty.of("brightness");
    private static final EnumProperty<Mount> MOUNT = EnumProperty.of("mount", Mount.class);
    private static BlockState lamp, pendant, wall, modern, layer, large, halo, lantern, part, chain;

    private enum Mount implements StringIdentifiable {
        PIER, HANGING, WALL;
        public String asString() { return name().toLowerCase(java.util.Locale.ROOT); }
    }

    // A small stand-in for each foreign block's state contract. No optional mod is
    // required on the test classpath and a vanilla LIT property alone is never enough.
    private static BlockState fixture(String id, Property<?>... keys) {
        var block = new Block(AbstractBlock.Settings.create()) {
            @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
                builder.add(keys);
            }
        };
        return Registry.register(Registries.BLOCK, Identifier.of(id), block).getDefaultState();
    }

    @BeforeAll
    static void init() {
        BookshelfBlockTest.registerFurniture();
        lamp = Oikos.GEORGIAN_PICTURE_LIGHT.getDefaultState();
        pendant = Oikos.LIGHTS.stream().filter(l -> l instanceof CeilingLightBlock).findFirst().orElseThrow().getDefaultState();
        wall = fixture("erydon:test_light_wall", LIT, HORIZONTAL_FACING, FRAME).with(LIT, true);
        modern = fixture("erydon:test_light_modern", LIT, HORIZONTAL_FACING, FRAME)
                .with(HORIZONTAL_FACING, Direction.WEST).with(LIT, true);
        layer = fixture("erydon:test_layer_vertical", LAYERS, HORIZONTAL_FACING).with(HORIZONTAL_FACING, Direction.WEST);
        large = fixture("erydon:test_light_pendant", LIT, FRAME).with(LIT, true);
        halo = fixture("erydon:light_pendant_halo", LIT).with(LIT, true);
        lantern = fixture("daedalon:test_lantern", LIT, MOUNT, PictureLightBlock.SIZE, BRIGHTNESS)
                .with(LIT, true).with(MOUNT, Mount.HANGING).with(BRIGHTNESS, false);
        part = fixture("daedalon:lantern_part", OFFSET);
        chain = fixture("daedalon:lantern_chain", PictureLightBlock.SIZE);
    }

    @Test
    void filtersDistinguishStandaloneFittingsFromRackLightsAndBlinds() {
        assertEquals(Family.LANTERNS, family(lantern));
        assertEquals(Family.PENDANTS, family(pendant));
        assertEquals(Family.WALL, family(wall));
        for (var fixture : Oikos.LIGHTS)
            assertTrue(Family.LIGHTS.includes(family(fixture.getDefaultState())));
        for (var rack : Oikos.WINE_RACKS.values())
            assertEquals(Family.WINE, family(rack.getDefaultState()));
        assertEquals(Family.BLINDS, family(Oikos.JOINERY.get("oak_blinds").getDefaultState()));
        for (var type : Family.values()) {
            assertTrue(Family.ALL.includes(type));
            assertEquals(type == Family.WINE, Family.WINE.includes(type));
            assertEquals(type == Family.LANTERNS, Family.LANTERNS.includes(type));
        }
        assertFalse(Family.LIGHTS.includes(Family.BLINDS));
        assertFalse(Family.LIGHTS.includes(Family.WINE));
    }

    @Test
    void allFourSpotlightsAreSelectableTogetherAndKeepTheirFinishWhenSwitched() {
        var world = new Scene();
        int finishes = 0;
        for (var light : Oikos.LIGHTS) {
            if (!light.fixture().spotlight()) continue;
            finishes++;
            assertEquals(2, light.getStateManager().getStates().size());
            for (var state : light.getStateManager().getStates()) {
                world.put(A, state);
                assertEquals(Family.SPOTLIGHTS, family(state));
                assertTrue(candidate(state));
                assertTrue(apply(world, List.of(A), null));
                assertSame(state.cycle(LIT), world.state(A));
            }
        }
        assertEquals(4, finishes);
        assertFalse(Family.SPOTLIGHTS.includes(family(pendant)));
    }

    @Test
    void bedroomSwitchesKeepTheSelectedShadeAndFacing() {
        var world = new Scene();
        for (var light : Oikos.LIGHTS) {
            if (!light.fixture().id.endsWith("_table_lamp")) continue;
            for (var state : light.getStateManager().getStates()) {
                world.put(A, state);
                assertTrue(candidate(state));
                assertTrue(apply(world, List.of(A), null));
                assertSame(state.cycle(LIT), world.state(A));
            }
        }
    }

    @Test
    void overlappingSwitchesReadActualLightsAndRespectManualChanges() {
        var world = new Scene();
        world.put(A, lamp);
        world.put(B, lantern);
        world.put(C, wall);
        var entrance = List.of(A, B);
        var bedside = List.of(C, B);
        assertTrue(apply(world, entrance, null));
        assertFalse(world.state(A).get(LIT));
        assertFalse(world.state(B).get(LIT));
        assertTrue(apply(world, bedside, null)); // mixed group turns on
        assertSame(lantern, world.state(B)); // dim setting preserved
        assertSame(wall, world.state(C));
        assertFalse(world.state(A).get(LIT));
        assertTrue(apply(world, bedside, null));
        world.put(A, lamp); // manual switch
        assertTrue(apply(world, entrance, null));
        assertSame(lamp, world.state(A));
        assertSame(lantern, world.state(B));
        assertFalse(world.state(C).get(LIT));
        int writes = world.writes;
        assertTrue(apply(world, entrance, true));
        assertEquals(writes, world.writes);
    }

    @Test
    void pendantAlwaysLinksToCeilingAndFindsTheNewBulb() {
        for (var state : List.of(pendant, large)) {
            var world = new Scene();
            world.put(A, state);
            world.put(A.down(), state);
            assertEquals(A, resolve(world, A.down()).anchor());
            world.put(A.down(2), state);
            assertEquals(A.down(2), resolve(world, A).bottom());
            world.autoPropagate = true;
            assertTrue(apply(world, List.of(A, A.down(), A), null));
            assertEquals(1, world.writes, "owner callback changes the entire fitting");
            assertFalse(world.state(A).get(LIT));
            assertFalse(world.state(A.down(2)).get(LIT));
        }
    }

    @Test
    void erydonWallStacksStopAtAFrameOrOrientationChange() {
        var world = new Scene();
        world.put(A, wall);
        world.put(A.up(), wall);
        world.put(A.down(), wall.cycle(FRAME));
        world.put(A.up(2), wall.cycle(HORIZONTAL_FACING));
        assertEquals(A, resolve(world, A.up()).anchor());
        assertTrue(apply(world, List.of(A, A.up()), false));
        assertEquals(2, world.writes);
        assertFalse(world.state(A.up()).get(LIT));
        assertTrue(world.state(A.up(2)).get(LIT));
        assertTrue(world.state(A.down()).get(LIT));
    }

    @Test
    void modernMountChecksTheActualWallPlane() {
        var world = new Scene();
        for (int y = 0; y < 4; y++) world.put(A.up(y), modern);
        world.put(A.west(), layer.with(LAYERS, 3));
        world.put(A.west().up(), layer.with(LAYERS, 3));
        world.put(A.west().up(2), layer.with(LAYERS, 4));
        world.put(A.west().up(3), layer.with(LAYERS, 4).with(HORIZONTAL_FACING, Direction.SOUTH));
        assertEquals(A, resolve(world, A.up()).anchor());
        assertTrue(apply(world, List.of(A.up()), false));
        assertEquals(2, world.writes);
        assertTrue(world.state(A.up(2)).get(LIT));
        assertEquals(A.up(3), resolve(world, A.up(3)).anchor());
        world.put(A.west().up(2), layer.with(LAYERS, 8));
        world.put(A.west().up(3), layer.with(HORIZONTAL_FACING, Direction.EAST));
        assertEquals(A.up(2), resolve(world, A.up(3)).anchor(), "opposite face is flush");
    }

    @Test
    void daedalonResolvesOwnedPartsAndFollowsExtensionsOnlyToAHangingLantern() {
        var world = new Scene();
        world.put(A, chain);
        world.put(A.down(), chain);
        world.put(A.down(2), lantern);
        world.put(A.down(3), part.with(OFFSET, 0));
        assertEquals(A.down(2), resolve(world, A.down(3)).anchor());
        assertEquals(A.down(2), resolve(world, A).anchor());
        assertTrue(apply(world, List.of(A, A.down(2), A.down(3)), null));
        assertEquals(1, world.writes);
        assertSame(lantern.with(LIT, false), world.state(A.down(2)));
        world.put(A.down(2), lantern.with(MOUNT, Mount.PIER));
        assertNull(resolve(world, A));
        assertNull(resolve(world, A.down(3)));
        world.put(A.down(), part.with(OFFSET, 1));
        assertNull(resolve(world, A.down()));
        world.put(A.down(2), lantern.with(MOUNT, Mount.WALL).with(PictureLightBlock.SIZE, PictureLightBlock.Size.LARGE));
        assertEquals(A.down(2), resolve(world, A.down()).anchor());
        assertEquals(A.down(2), resolve(world, A.down(3)).anchor());
    }

    @Test
    void preflightProtectsTheWholeGroupIncludingPartsAndHaloEdges() {
        var world = new Scene();
        world.put(A, lamp);
        for (var state : List.of(large, pendant, wall, modern)) {
            world.put(B, state);
            world.put(B.up(), state);
            world.deny = B.up();
            assertFalse(apply(world, List.of(A, B), null));
        }
        world.put(B.up(), Blocks.AIR.getDefaultState());
        world.put(B, lantern);
        world.deny = B.down();
        assertFalse(apply(world, List.of(A, B), null));
        world.put(B, large);
        world.deny = B.east();
        assertFalse(apply(world, List.of(A, B), null));
        world.deny = null;
        world.unloaded = B.south(2).east(2);
        assertFalse(apply(world, List.of(A, B), null));
        assertEquals(0, world.writes);
    }

    @Test
    void staleLinksAndHelpersCannotOperateUnrelatedBlocks() {
        var world = new Scene();
        world.put(A, halo);
        world.put(B, Blocks.FURNACE.getDefaultState());
        assertFalse(candidate(world.state(A)));
        assertFalse(candidate(world.state(B)));
        assertTrue(candidate(lamp));
        assertTrue(candidate(lantern));
        assertTrue(candidate(modern));
        assertFalse(apply(world, List.of(A, B, C), true));
        world.put(C, lamp);
        assertFalse(apply(world, Collections.nCopies(SwitchData.MAX_LIGHTS + 1, C), false));
        assertTrue(apply(world, List.of(A, B, C), false));
        assertEquals(1, world.writes);
        assertFalse(world.state(C).get(LIT));
    }

    @Test
    void failedWriteRestoresEarlierChanges() {
        var world = new Scene();
        world.put(A, lamp);
        world.put(B, lamp);
        world.refuse = B;
        assertFalse(apply(world, List.of(A, B), null));
        assertSame(lamp, world.state(A));
        assertSame(lamp, world.state(B));
    }

    @Test
    void wineRackWallsAreOneLightAndStaySeparateAcrossWoodsFacingsAndGaps() {
        for (var rack : Oikos.WINE_RACKS.values()) for (var front : Direction.Type.HORIZONTAL) {
            var world = new Scene();
            var side = front.rotateYClockwise();
            var top = A.up(2).offset(side);
            var panel = List.of(A, A.up(), A.up(2), top, top.offset(side), top.offset(side).down());
            var dark = rack.getDefaultState().with(HORIZONTAL_FACING, front);
            var other = Oikos.WINE_RACKS.values().stream().filter(block -> block != rack).findFirst().orElseThrow();
            for (var pos : panel) world.put(pos, dark);
            world.put(top, dark.with(WineRackBlock.OPEN, true).with(LIT, true));
            world.put(A.offset(front), dark);
            world.put(A.down(), dark.cycle(HORIZONTAL_FACING));
            world.put(A.offset(side.getOpposite()), other.getDefaultState().with(HORIZONTAL_FACING, front));
            world.put(top.offset(side, 2).up(), dark);
            for (var pos : panel) {
                var fixture = resolve(world, pos);
                assertEquals(A, fixture.anchor());
                assertEquals(panel.size(), fixture.panel().size());
                assertTrue(fixture.panel().containsAll(panel));
            }
            var before = new HashMap<>(world);
            assertTrue(apply(world, List.of(top, A, A.up()), null));
            assertEquals(panel.size()-1, world.writes);
            before.forEach((p, state) -> assertSame(state.with(LIT, panel.contains(p)), world.state(p)));
            assertTrue(apply(world, List.of(A), null));
            before.forEach((p, state) -> assertSame(state.with(LIT, false), world.state(p)));
        }
    }

    @Test
    void racksDriveMixedSwitchesAndProtectTheWholeCircuitOnFailure() {
        var world = new Scene();
        var rack = Oikos.WINE_RACKS.get("walnut_wine_rack").getDefaultState().with(WineRackBlock.OPEN, true);
        var blind = Oikos.JOINERY.get("oak_blinds").getDefaultState();
        var far = A.east().up();
        for (var pos : List.of(A, A.east(), far)) world.put(pos, rack);
        world.put(B, lamp.with(LIT, false));
        world.put(C, blind.with(POSITION, TILTED));
        var group = List.of(B, C, A);
        var before = new HashMap<>(world);
        world.deny = far;
        assertFalse(apply(world, group, true));
        world.deny = null;
        world.unloaded = far.up();
        assertFalse(apply(world, group, true));
        assertEquals(0, world.writes);
        world.unloaded = null;
        world.refuse = far;
        assertFalse(apply(world, group, true));
        assertEquals(before, world);
        world.refuse = null;
        for (var on : List.of(true, false)) {
            assertTrue(apply(world, group, null));
            for (var pos : List.of(A, A.east(), far)) assertSame(rack.with(LIT, on), world.state(pos));
            assertEquals(on, world.state(B).get(LIT));
            assertEquals(on ? RAISED : CLOSED, world.state(C).get(POSITION));
        }
        // A rack alone is enough to put a linked blind in on/off mode.
        for (var expected : List.of(RAISED, CLOSED)) {
            assertTrue(apply(world, List.of(C, far), null));
            assertEquals(expected, world.state(C).get(POSITION));
            assertEquals(expected == RAISED, world.state(A).get(LIT));
        }
    }

    @Test
    void blindClustersAreOneLinkAndCycleInAllFourDirections() {
        for (var front : Direction.Type.HORIZONTAL) {
            var world = new Scene();
            var side = front.rotateYClockwise();
            var right = A.offset(side);
            var edge = right.offset(side).up();
            var panel = List.of(A, A.up(), right, right.up(), edge);
            var blind = Oikos.JOINERY.get("oak_blinds").getDefaultState().with(HORIZONTAL_FACING, front);
            for (var pos : panel) world.put(pos, blind);
            world.put(A.offset(front), blind); // Parallel, one block behind.
            world.put(A.down(), blind.cycle(HORIZONTAL_FACING));
            var other = Oikos.JOINERY.get("walnut_blinds").getDefaultState().with(HORIZONTAL_FACING, front);
            world.put(A.offset(side.getOpposite()), other);
            world.put(edge.offset(side).up(), blind); // Diagonal contact.
            var anchor = resolve(world, A).anchor();
            for (var pos : panel) {
                var fixture = resolve(world, pos);
                assertEquals(anchor, fixture.anchor());
                assertEquals(panel.size(), fixture.panel().size());
            }
            var previous = CLOSED;
            for (var next : List.of(RAISED, TILTED, CLOSED)) {
                assertEquals(next, previous.next());
                // A legacy switch can have a separate link to each column.
                assertTrue(apply(world, List.of(A.up(), right, edge), null));
                for (var pos : panel) assertEquals(next, world.state(pos).get(POSITION));
                assertSame(blind, world.state(A.offset(front)));
                assertSame(blind.cycle(HORIZONTAL_FACING), world.state(A.down()));
                assertSame(other, world.state(A.offset(side.getOpposite())));
                assertSame(blind, world.state(edge.offset(side).up()));
                previous = next;
            }
            assertEquals(panel.size() * 3, world.writes);
            // A pasted or individually edited section rejoins its neighbours.
            world.put(edge, blind.with(POSITION, RAISED));
            assertTrue(apply(world, List.of(right), false, TILTED));
            for (var pos : panel) assertEquals(TILTED, world.state(pos).get(POSITION));
            world.deny = A;
            assertFalse(apply(world, List.of(edge), null));
            world.deny = null;
            world.refuse = A;
            assertFalse(apply(world, List.of(edge), null));
            world.refuse = null;
            world.unloaded = A.offset(side.getOpposite());
            assertFalse(apply(world, List.of(edge), null));
            for (var pos : panel) assertEquals(TILTED, world.state(pos).get(POSITION));
        }
    }

    @Test
    void debugFacingPreservesBlindColumnsAndFlipsWidePanelsWithoutSplittingThem() {
        for (var front : Direction.Type.HORIZONTAL) {
            var world = new Scene();
            var next = front.rotateYCounterclockwise();
            var blind = Oikos.JOINERY.get("walnut_blinds").getDefaultState().with(HORIZONTAL_FACING, front)
                    .with(POSITION, TILTED);
            world.put(A, blind);
            world.put(A.up(), blind);
            assertTrue(rotateBlind(world, A, next));
            assertSame(blind.with(HORIZONTAL_FACING, next), world.state(A.up()));
            var right = A.offset(front);
            world.put(right, world.state(A));
            world.deny = right;
            assertFalse(rotateBlind(world, A, front));
            world.deny = null;
            world.refuse = right;
            assertFalse(rotateBlind(world, A, front));
            for (var pos : List.of(A, A.up(), right)) assertSame(blind.with(HORIZONTAL_FACING, next), world.state(pos));
            world.refuse = null;
            assertTrue(rotateBlind(world, A.up(), front));
            for (var pos : List.of(A, A.up(), right)) {
                assertSame(blind.with(HORIZONTAL_FACING, next.getOpposite()), world.state(pos));
                assertEquals(3, resolve(world, pos).panel().size());
            }
        }
    }

    @Test
    void separateBlindsResynchroniseAndLightsDetermineAMixedSwitch() {
        var world = new Scene();
        var blind = Oikos.JOINERY.get("walnut_blinds").getDefaultState();
        world.put(A, blind.with(POSITION, TILTED));
        world.put(B, blind);
        assertTrue(apply(world, List.of(A, B), null));
        for (var pos : List.of(A, B)) assertEquals(RAISED, world.state(pos).get(POSITION));
        assertTrue(apply(world, List.of(A, B), null));
        for (var pos : List.of(A, B)) assertEquals(TILTED, world.state(pos).get(POSITION));
        world.put(C, lamp.with(LIT, true));
        for (var expected : List.of(CLOSED, RAISED, CLOSED)) {
            assertTrue(apply(world, List.of(A, C, B), null));
            assertEquals(expected == RAISED, world.state(C).get(LIT));
            for (var pos : List.of(A, B)) assertEquals(expected, world.state(pos).get(POSITION));
        }
        assertTrue(apply(world, List.of(A, B), true));
        assertTrue(apply(world, List.of(A, B), false));
        assertEquals(CLOSED, world.state(A).get(POSITION));
    }

    @Test
    void blindsUseTheSamePermissionsAndRollbackAsLamps() {
        var world = new Scene();
        var blind = Oikos.JOINERY.get("oak_blinds").getDefaultState();
        var neighbour = blind.cycle(HORIZONTAL_FACING);
        for (int i = 0; i < 5; i++) world.put(A.up(i), blind);
        world.put(A.up(5), neighbour);
        world.put(B, lamp.with(LIT, false));
        assertTrue(candidate(blind));
        assertEquals(A.up(4), resolve(world,A).anchor());
        assertEquals(A, resolve(world,A.up(4)).bottom());
        world.deny = A.up(2);
        assertFalse(apply(world, List.of(B,A.up(4)), true));
        assertEquals(0, world.writes);
        world.deny = null;
        assertTrue(apply(world, List.of(A), false, BlindBlock.Position.TILTED));
        world.refuse = B;
        assertFalse(apply(world, List.of(A,B), true));
        for (int i = 0; i < 5; i++) assertEquals(BlindBlock.Position.TILTED, world.state(A.up(i)).get(BlindBlock.POSITION));
        world.refuse = null;
        assertTrue(apply(world, List.of(B,A), null));
        assertTrue(world.state(B).get(LIT));
        for (int i = 0; i < 5; i++) assertEquals(BlindBlock.Position.RAISED, world.state(A.up(i)).get(BlindBlock.POSITION));
        assertSame(neighbour, world.state(A.up(5)));
        assertTrue(apply(world, List.of(A.up(3),B), null));
        assertFalse(world.state(B).get(LIT));
        assertSame(blind, world.state(A));
    }

    private static final class Scene extends HashMap<BlockPos, BlockState> implements Access {
        private int writes;
        private BlockPos deny, unloaded, refuse;
        private boolean autoPropagate;
        public boolean loaded(BlockPos pos) { return !pos.equals(unloaded); }
        public BlockState state(BlockPos pos) { return getOrDefault(pos, Blocks.AIR.getDefaultState()); }
        public boolean permitted(BlockPos pos) { return loaded(pos) && !pos.equals(deny); }
        public boolean set(BlockPos pos, BlockState state) {
            if (pos.equals(refuse)) return false;
            writes++;
            put(pos, state);
            if (autoPropagate) replaceAll((p, old) -> old.isOf(state.getBlock()) ? old.with(LIT, state.get(LIT)) : old);
            return true;
        }
    }
}
