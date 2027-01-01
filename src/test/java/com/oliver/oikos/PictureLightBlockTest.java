package com.oliver.oikos;

import com.oliver.oikos.client.DoorTargeting;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.enums.SlabType;
import net.minecraft.entity.ai.pathing.NavigationType;
import net.minecraft.fluid.FluidState;
import net.minecraft.item.BlockItem;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.oliver.oikos.CeilingLightBlock.PART;
import static com.oliver.oikos.CeilingLightBlock.Part;
import static com.oliver.oikos.PanellingBlock.LAYERS;
import static com.oliver.oikos.PictureLightBlock.*;
import static org.junit.jupiter.api.Assertions.*;

class PictureLightBlockTest {
    private static final BlockPos WALL = new BlockPos(-16, 71, 15);
    private static PictureLightBlock light;

    @BeforeAll
    static void register() {
        BookshelfBlockTest.registerFurniture();
        light = Oikos.GEORGIAN_PICTURE_LIGHT;
    }

    @Test
    void bothSwitchPositionsLeaveThePassageAndVanillaLightingAlone() {
        assertSame(light, assertInstanceOf(BlockItem.class, light.asItem()).getBlock());
        assertTrue(light.getDefaultState().get(LIT));
        assertEquals(256, light.getStateManager().getStates().size());
        var world = new Wall();
        world.blocks.put(WALL, Blocks.STONE.getDefaultState());
        for (var state : light.getStateManager().getStates()) {
            var front = state.get(FACING);
            var pos = WALL.offset(front);
            assertTrue(supports(world.getBlockState(WALL), world, WALL, front));
            assertFalse(supports(Blocks.OAK_SLAB.getDefaultState(), world, WALL, front));
            assertEquals(state.get(OFFSET) / 8.0, inset(world, pos, state));
            assertEquals(0, state.getLuminance());
            assertFalse(state.isOpaque());
            assertFalse(state.isToolRequired());
            assertFalse(state.hasBlockEntity());
            assertTrue(state.getCollisionShape(world, pos).isEmpty());
            assertTrue(state.canPathfindThrough(NavigationType.LAND));
            assertTrue(state.canPathfindThrough(NavigationType.AIR));
            for (var rotation : BlockRotation.values()) {
                assertSame(state.with(FACING, rotation.rotate(front)), state.rotate(rotation));
            }
            for (var mirror : BlockMirror.values()) {
                assertSame(state.with(FACING, mirror.apply(front)), state.mirror(mirror));
            }
            var air = Blocks.AIR.getDefaultState();
            assertSame(state, state.getStateForNeighborUpdate(front, air, null, pos, pos.offset(front)));
            assertSame(state, state.getStateForNeighborUpdate(front.getOpposite(), air, null, pos, WALL));
        }
    }

    @Test
    void bothFacesFollowTheActualCarvingAtEveryDepthWithoutChangingTheLightState() {
        var world = new Wall();
        for (var panel : Oikos.PANELLING) {
            for (var growth : Direction.Type.HORIZONTAL) {
                for (int layers = 1; layers <= 8; layers++) {
                    var wall = panel.getDefaultState().with(FACING, growth).with(LAYERS, layers);
                    world.blocks.put(WALL, wall);
                    for (var side : Direction.Type.VERTICAL) {
                        assertEquals(layers == 8, supports(wall, world, WALL, side));
                    }
                    var body = wall.getOutlineShape(world, WALL).getBoundingBox().offset(WALL);
                    for (var front : Direction.Type.HORIZONTAL) {
                        var state = light.getDefaultState().with(FACING, front);
                        var pos = WALL.offset(front);
                        var next = state.getStateForNeighborUpdate(front.getOpposite(), wall, null, pos, WALL);
                        if (growth.getAxis() != front.getAxis()) {
                            assertSame(state, next);
                            continue;
                        }
                        assertSame(state, next);
                        assertEquals(front == growth ? 1 - layers / 8.0 : 0, inset(world, pos, state));
                        var axis = front.getAxis();
                        boolean positive = front.getDirection() == Direction.AxisDirection.POSITIVE;
                        double face = positive ? body.getMax(axis) : body.getMin(axis);
                        var opening = Vec3d.ofBottomCenter(WALL).withAxis(axis, face)
                                .offset(front, 30.5 / 64).add(0, 36 / 64., 0);
                        assertEquals(opening, source(world, pos, state));
                        var shape = state.getOutlineShape(world, pos);
                        assertSame(shape, state.cycle(LIT).getOutlineShape(world, pos));
                        var bounds = shape.getBoundingBox().offset(pos);
                        assertEquals(face, positive ? bounds.getMin(axis) : bounds.getMax(axis));
                        assertEquals(34.5 / 64, bounds.getMax(axis) - bounds.getMin(axis));
                        assertEquals(WALL.getY() + 36 / 64., bounds.minY);
                        assertEquals(WALL.getY() + 52.25 / 64, bounds.maxY);
                    }
                }
            }
        }
    }

    @Test
    void wallLampFollowsTheNearestBoardOnItsAxis() {
        var world = new Wall();
        var panel = Oikos.PANELLING.get(0).getDefaultState();
        for (var front : Direction.Type.HORIZONTAL) {
            var state = light.getDefaultState().with(FACING, front);
            int side = PanellingBlock.bit(front.rotateYClockwise());
            int corner = side | PanellingBlock.bit(front.getOpposite());
            assertFalse(supports(PanellingBlock.withFaces(panel, side), world, WALL, front));
            var support = PanellingBlock.withFaces(panel, corner);
            assertTrue(supports(support, world, WALL, front));
            world.blocks.put(WALL, support);
            assertEquals(.875, inset(world, WALL.offset(front), state));
            world.blocks.put(WALL, PanellingBlock.withFaces(panel, corner | PanellingBlock.bit(front)));
            assertEquals(0, inset(world, WALL.offset(front), state));
        }
    }

    @Test
    void grazingRaysHitTheRoseArmAndShadeEvenWhenTheyNeverCrossTheOwner() {
        for (var front : Direction.Type.HORIZONTAL) {
            var world = new Wall();
            var owner = WALL.offset(front);
            var state = light.getDefaultState().with(FACING, front);
            world.blocks.put(owner, state);
            var panel = Oikos.PANELLING.get(0).getDefaultState().with(FACING, front);
            for (int layers = 1; layers < 8; layers++) {
                world.blocks.put(WALL, panel.with(LAYERS, layers));
                var mount = Vec3d.ofBottomCenter(WALL).offset(front, layers / 8. - .5);
                var shape = state.getOutlineShape(world, owner);
                for (var point : List.of(mount.add(0, 46 / 64., 0).offset(front, 1 / 64.),
                        mount.add(0, 46 / 64., 0).offset(front, 5.6 / 64),
                        mount.add(0, 49 / 64., 0).offset(front, 17 / 64.),
                        mount.add(0, 43.4 / 64, 0).offset(front, 30.5 / 64),
                        mount.add(0, 38 / 64., 0).offset(front, 30.5 / 64))) {
                    if (!BlockPos.ofFloored(point).equals(WALL)) continue;
                    for (var view : List.of(front.rotateYClockwise(), front.rotateYCounterclockwise())) {
                        var eye = point.offset(view, -1.5);
                        var end = point.offset(view, 1.5);
                        var miss = BlockHitResult.createMissed(end, view, BlockPos.ofFloored(end));
                        var actual = DoorTargeting.pick(world, eye, miss, null);
                        assertEquals(HitResult.Type.BLOCK, actual.getType());
                        assertEquals(owner, actual.getBlockPos());
                        assertEquals(view.getOpposite(), actual.getSide());
                        var exact = shape.raycast(eye, end, owner);
                        assertNotNull(exact);
                        assertEquals(exact.getPos(), actual.getPos());

                        var packet = DoorTargeting.interactionHit(world, actual);
                        assertEquals(owner, packet.getBlockPos());
                        assertEquals(owner, BlockPos.ofFloored(packet.getPos()));
                        assertEquals(actual.getSide(), packet.getSide());
                        assertSame(packet, DoorTargeting.interactionHit(world, packet));
                        var stop = point.offset(view, -.4);
                        var nearer = new BlockHitResult(stop, view.getOpposite(), WALL, false);
                        assertSame(nearer, DoorTargeting.pick(world, eye, nearer, null));
                    }
                }
            }
        }
    }

    @Test
    void eachFittingHasOneItemNoCollisionAndTracksOnlyItsOwnSupport() {
        assertEquals(20, Oikos.LIGHTS.size());
        var world = new Wall();
        var air = Blocks.AIR.getDefaultState();
        var wall = Oikos.PANELLING.get(0).getDefaultState().with(LAYERS, 1);
        for (var lamp : Oikos.LIGHTS) {
            var fixture = lamp.fixture();
            assertSame(lamp, assertInstanceOf(BlockItem.class, lamp.asItem()).getBlock());
            int variants = fixture.spotlight() ? 1 : lamp.wallMounted() ? 64 : fixture.pendant() ? 32
                    : fixture == LightFixture.GOTHIC_DESK ? 12 : 8;
            int options = fixture.picture() || fixture == LightFixture.MODERN_TABLE || fixture.deskLamp() ? 2 : 1;
            if (fixture.tableLamp()) {
                options *= 7;
                assertEquals(SilkColour.IVORY, lamp.getDefaultState().get(silkProperty(fixture)));
            }
            assertEquals(fixture == LightFixture.GEORGIAN_TABLE || fixture == LightFixture.MODERN_TABLE,
                    lamp.getDefaultState().contains(FABRIC));
            assertEquals(variants * 2 * options, lamp.getStateManager().getStates().size());
            assertEquals(fixture == LightFixture.GOTHIC_TABLE, lamp.getDefaultState().contains(SILK));
            assertEquals(fixture == LightFixture.MODERN_TABLE, lamp.getDefaultState().contains(SHADE));
            assertEquals(fixture.pendant(), lamp instanceof CeilingLightBlock);
            for (var front : Direction.Type.HORIZONTAL) {
                var state = fixture.spotlight() ? lamp.getDefaultState() : lamp.getDefaultState().with(FACING, front);
                var face = switch (fixture.mount) {
                    case WALL -> front;
                    case DESK -> Direction.UP;
                    case CEILING -> Direction.DOWN;
                };
                var pos = WALL.offset(front);
                world.blocks.put(WALL, wall.with(FACING, front));
                double recess = lamp.wallMounted() ? .875 : 0;
                assertEquals(recess, inset(world, pos, state));
                var aperture = Vec3d.ofBottomCenter(pos).add(0, fixture.sourceY / 64, 0)
                        .offset(front, fixture.sourceDepth / 64 - .5 - recess);
                assertEquals(aperture, source(world, pos, state));
                assertTrue(state.getCollisionShape(world, pos).isEmpty());
                var shape = state.getOutlineShape(world, pos);
                assertFalse(shape.isEmpty());
                assertSame(shape, state.cycle(LIT).getOutlineShape(world, pos));
                assertEquals(0, state.getLuminance());
                assertFalse(state.hasBlockEntity());
                assertEquals(!lamp.wallMounted(), state.getStateForNeighborUpdate(face.getOpposite(), air, null, pos,
                        pos.offset(face.getOpposite())).isAir());
                if (fixture.mount == LightFixture.Mount.DESK) {
                    assertEquals(0, shape.getMin(Direction.Axis.Y));
                    for (var table : Oikos.TABLES) assertSame(state, state.getStateForNeighborUpdate(
                            Direction.DOWN, table.getDefaultState(), null, pos, pos.down()));
                }
                if (fixture.mount == LightFixture.Mount.CEILING) assertEquals(1, shape.getMax(Direction.Axis.Y));
            }
        }
    }

    @Test
    void deskLampsFaceTheBuilderAndSaveAllEightHeadings() {
        var names = List.of("north", "north_east", "east", "south_east", "south", "south_west", "west", "north_west");
        var lookup = Registries.BLOCK.getReadOnlyWrapper();
        var world = new Wall();
        world.blocks.put(WALL.down(), Blocks.OAK_SLAB.getDefaultState());
        for (var block : Oikos.LIGHTS) {
            var start = block.getDefaultState();
            assertEquals(block.fixture().id.endsWith("_desk_lamp"), start.contains(DIAGONAL));
            if (!start.contains(DIAGONAL)) continue;
            assertFalse(diagonal(start));
            var state = start.with(LIT, false).with(sizeProperty(block.fixture()), Size.LARGE);
            for (int i = 0; i < 8; i++) {
                assertEquals(names.get(i), DebugStickProperties.deskHeading(state));
                for (float side : new float[]{-22.4f, 0, 22.4f}) {
                    assertSame(state, deskPlacement(state, 45 * i + side - 360));
                }
                var saved = NbtHelper.fromBlockState(state);
                assertSame(state, NbtHelper.toBlockState(lookup, saved));
                saved.getCompound("Properties").remove("diagonal");
                assertSame(state.with(DIAGONAL, false), NbtHelper.toBlockState(lookup, saved));
                assertSame(deskPlacement(state, 45 * (i + 2)), state.rotate(BlockRotation.CLOCKWISE_90));
                assertSame(deskPlacement(state, -45 * i), state.mirror(BlockMirror.FRONT_BACK));
                assertSame(deskPlacement(state, 180 - 45 * i), state.mirror(BlockMirror.LEFT_RIGHT));
                var shape = state.getOutlineShape(world, WALL);
                var opening = source(world, WALL, state);
                assertNotNull(shape.raycast(opening.add(0, 1, 0), opening.add(0, -.1, 0), WALL));
                if (block.fixture() == LightFixture.GEORGIAN_DESK) {
                    // Follow the outer part of the long shade, then probe
                    // the empty corner its overall bounding box would fill.
                    double angle = i * Math.PI / 4;
                    var across = new Vec3d(Math.cos(angle), 0, Math.sin(angle));
                    var edge = opening.add(across.multiply(24.0 / 64));
                    assertNotNull(shape.raycast(edge.add(0, 1, 0), edge, WALL));
                    var empty = opening.add(new Vec3d(-across.z, 0, across.x).multiply(22.0 / 64));
                    if (diagonal(state)) assertTrue(shape.getBoundingBox().offset(WALL).contains(empty));
                    assertNull(shape.raycast(empty.add(0, 1, 0), empty, WALL));
                }
                var next = DebugStickProperties.turnDeskLamp(state, false);
                assertSame(state, DebugStickProperties.turnDeskLamp(next, true));
                state = next;
            }
            assertSame(start.with(LIT, false).with(sizeProperty(block.fixture()), Size.LARGE), state);
        }
    }

    @Test
    void freestandingWallLightsKeepTheirApertureAndPickingShapeInStep() {
        var world = new Wall();
        for (var lamp : Oikos.LIGHTS) {
            if (!lamp.wallMounted()) continue;
            assertEquals(0, lamp.getDefaultState().get(OFFSET));
            assertEquals(0, extension(lamp.getDefaultState()));
            for (var state : lamp.getStateManager().getStates()) {
                var front = state.get(FACING);
                var pos = WALL.offset(front);
                var base = state.with(OFFSET, 0);
                var delta = Vec3d.ZERO.offset(front, -state.get(OFFSET) / 8.);
                var shape = state.getOutlineShape(world, pos);
                var before = base.getOutlineShape(world, pos).getBoundingBox();
                assertEquals(before.offset(delta), shape.getBoundingBox());
                assertEquals(0, source(world, pos, base).add(delta).distanceTo(source(world, pos, state)), 1e-10);
                assertTrue(before.getMin(front.getAxis()) >= 0 && before.getMax(front.getAxis()) <= 1);
                assertSame(state, state.getStateForNeighborUpdate(front.getOpposite(), Blocks.AIR.getDefaultState(),
                        null, pos, WALL));
                if (extension(state) > 0) {
                    assertEquals(55/64., sourceDepth(state), 1e-9);
                    assertTrue(before.getMax(front.getAxis()) - before.getMin(front.getAxis()) > .9);
                }
            }
        }
    }

    @Test
    void onlyGothicDeskHasAGrandSizeAndAllSavedSizesKeepTheirNames() {
        var lookup = Registries.BLOCK.getReadOnlyWrapper();
        for (var block : Oikos.LIGHTS) {
            if (block.fixture().spotlight()) continue;
            var property = sizeProperty(block.fixture());
            boolean candle = block.fixture() == LightFixture.GOTHIC_DESK;
            assertEquals(candle, property.getValues().contains(Size.GRAND));
            assertEquals(candle, block.getDefaultState().contains(CANDLE_SIZE));
            if (!candle) continue;
            assertEquals(48, block.getStateManager().getStates().size());
            for (var state : block.getStateManager().getStates()) {
                var data = NbtHelper.fromBlockState(state);
                assertEquals(state.get(property).asString(), data.getCompound("Properties").getString("size"));
                assertSame(state, NbtHelper.toBlockState(lookup, data));
            }
        }
    }

    @Test
    void adjustableFixturesHaveLargerPickTargetsAndSpotlightsHaveOneSize() {
        var world = new Wall();
        for (var lamp : Oikos.LIGHTS) {
            var standard = lamp.getDefaultState();
            if (lamp.fixture().spotlight()) {
                assertEquals(java.util.Set.of(LIT), java.util.Set.copyOf(standard.getProperties()));
                continue;
            }
            var property = sizeProperty(lamp.fixture());
            assertEquals(Size.SMALL, standard.get(property));
            for (var dir : Direction.Type.HORIZONTAL) {
                var small = standard.with(FACING, dir);
                var large = small.cycle(property);
                assertEquals(Size.LARGE, large.get(property));
                assertFalse(large.cycle(LIT).get(LIT));
                var a = small.getOutlineShape(world, WALL).getBoundingBox();
                var b = large.getOutlineShape(world, WALL).getBoundingBox();
                assertTrue(b.getLengthX() > a.getLengthX() || b.getLengthZ() > a.getLengthZ(), large::toString);
                assertTrue(b.minY >= 0 && b.maxY <= 1);
                assertTrue(b.offset(WALL).expand(.02/64).contains(source(world, WALL, large)), large::toString);
                if (lamp instanceof CeilingLightBlock chain) {
                    var bottom = chain.join(large, large, Blocks.AIR.getDefaultState());
                    assertTrue(large(bottom));
                    assertEquals(Part.BOTTOM, bottom.get(PART));
                }
            }
        }
    }

    @Test
    void modernTableLampDefaultsToSquareAndKeepsTheSameBulbWhenChangingShades() {
        var world = new Wall();
        var square = Oikos.LIGHTS.stream().filter(b -> b.fixture() == LightFixture.MODERN_TABLE)
                .findFirst().orElseThrow().getDefaultState();
        assertEquals(Shade.SQUARE, square.get(SHADE));
        var round = square.cycle(SHADE);
        assertEquals(Shade.ROUND, round.get(SHADE));
        assertEquals(source(world, WALL, square), source(world, WALL, round));
        assertEquals(27.14 / 64, square.getOutlineShape(world, WALL).getBoundingBox().getLengthX(), 1e-6);
        assertEquals(30.72 / 64, round.getOutlineShape(world, WALL).getBoundingBox().getLengthX(), 1e-6);
        assertSame(square, round.cycle(SHADE));
    }

    @Test
    void changingTheDeskHeightMovesTheFootAndApertureTogether() {
        var world = new Wall();
        var owner = WALL.up();
        for (var lamp : Oikos.LIGHTS) {
            if (!lamp.deskMounted()) continue;
            for (var front : Direction.Type.HORIZONTAL) {
                var state = lamp.getDefaultState().with(FACING, front);
                world.blocks.put(owner, state);
                for (var wood : Oikos.WOODS) {
                    var board = Oikos.POLISHED.get(wood + "_polished_layer").getDefaultState();
                    for (int i = 1; i <= 8; i++) {
                        var bottom = board.with(LAYERS, i);
                        checkDesk(world, state, bottom, i * 8);
                        checkDesk(world, state, bottom.with(WoodLayerBlock.TOP, true), 64);
                    }
                }
                for (int i = 1; i <= 8; i++) {
                    var panel = Oikos.PANELLING.get(0).getDefaultState().with(LAYERS, i);
                    checkDesk(world, state, PanellingBlock.withFaces(panel, PanellingBlock.bit(Direction.DOWN)), i * 8);
                    checkDesk(world, state, PanellingBlock.withFaces(panel, PanellingBlock.bit(Direction.UP)), 64);
                }
                for (var table : Oikos.TABLES) {
                    checkDesk(world, state, table.getDefaultState().with(TableBlock.HEIGHT, TableBlock.Height.LOW), 32);
                    checkDesk(world, state, table.getDefaultState(), 64);
                }
                for (var piece : Oikos.BEDROOM) {
                    if (piece instanceof BedsideBlock bedside) checkDesk(world, state, bedside.getDefaultState(), 40);
                    if (piece instanceof DressingTableBlock table) checkDesk(world, state, table.getDefaultState(), 64);
                }
                for (var type : SlabType.values()) {
                    var slab = Blocks.OAK_SLAB.getDefaultState().with(Properties.SLAB_TYPE, type);
                    checkDesk(world, state, slab, type == SlabType.BOTTOM ? 32 : 64);
                }
                for (var key : List.of("oak_polished_layer_vertical", "walnut_polished_slice_vertical")) {
                    var narrow = Oikos.POLISHED.get(key).getDefaultState().with(LAYERS, 7);
                    assertFalse(supports(narrow, world, WALL, Direction.UP));
                    assertTrue(state.getStateForNeighborUpdate(Direction.DOWN, narrow, null, owner, WALL).isAir());
                }
            }
        }
    }

    private static void checkDesk(Wall world, BlockState state, BlockState support, int height) {
        var owner = WALL.up();
        var fixture = ((PictureLightBlock) state.getBlock()).fixture();
        var front = state.get(FACING);
        world.blocks.put(WALL, support);
        assertTrue(supports(support, world, WALL, Direction.UP));
        assertSame(state, state.getStateForNeighborUpdate(Direction.DOWN, support, null, owner, WALL));
        assertEquals(64 - height, deskDrop64(world, owner));
        var surface = Vec3d.ofBottomCenter(WALL).add(0, height / 64d, 0);
        var shape = state.getOutlineShape(world, owner);
        assertEquals(surface.y, shape.getBoundingBox().offset(owner).minY);
        assertSame(shape, state.cycle(LIT).getOutlineShape(world, owner));
        var expected = surface.offset(front, fixture.sourceDepth / 64 - .5).add(0, fixture.sourceY / 64, 0);
        assertEquals(expected, source(world, owner, state));
        if (height == 64) return;

        // A ray grazing the foot can stay entirely in the board's cell.
        var point = surface.add(0, 1 / 64d, 0);
        var eye = point.offset(front, 1.5);
        var end = point.offset(front, -1.5);
        var miss = BlockHitResult.createMissed(end, front.getOpposite(), BlockPos.ofFloored(end));
        var hit = DoorTargeting.pick(world, eye, miss, null);
        assertEquals(HitResult.Type.BLOCK, hit.getType());
        assertEquals(owner, hit.getBlockPos());
        assertEquals(WALL, BlockPos.ofFloored(hit.getPos()));
        assertEquals(front, hit.getSide());
        assertEquals(shape.raycast(eye, end, owner).getPos(), hit.getPos());
        var packet = DoorTargeting.interactionHit(world, hit);
        assertEquals(owner, packet.getBlockPos());
        assertEquals(owner, BlockPos.ofFloored(packet.getPos()));
        assertEquals(hit.getPos().add(0, 1 - height / 64d, 0), packet.getPos());
        assertEquals(front, packet.getSide());
        assertSame(packet, DoorTargeting.interactionHit(world, packet));
        var nearer = new BlockHitResult(point.offset(front, .45), front, WALL, false);
        assertSame(nearer, DoorTargeting.pick(world, eye, nearer, null));
    }

    @Test
    void onlyMatchingPendantsJoinAndTheSuspensionsSpanTheirEntireCell() {
        var world = new Wall();
        var air = Blocks.AIR.getDefaultState();
        for (var lamp : Oikos.LIGHTS) {
            if (!(lamp instanceof CeilingLightBlock pendant)) continue;
            var single = lamp.getDefaultState().with(LIT, false);
            var top = pendant.join(single, air, single);
            var bottom = pendant.join(single, top, air);
            var rod = pendant.join(bottom, top, single);
            assertEquals(Part.SINGLE, single.get(PART));
            assertEquals(Part.TOP, top.get(PART));
            assertEquals(Part.ROD, rod.get(PART));
            assertEquals(Part.BOTTOM, bottom.get(PART));
            assertSame(single, pendant.join(top, air, air));
            assertSame(bottom, pendant.join(rod, top, air));
            for (var other : Oikos.LIGHTS) {
                if (other != lamp) assertSame(single, pendant.join(top, air, other.getDefaultState()));
            }
            for (var segment : List.of(top, rod)) {
                var shape = segment.getOutlineShape(world, WALL);
                assertEquals(0, shape.getMin(Direction.Axis.Y));
                assertEquals(1, shape.getMax(Direction.Axis.Y));
                var origin = Vec3d.ofCenter(WALL);
                var centred = shape.raycast(origin.add(0, 0, -.5), origin.add(0, 0, .5), WALL);
                assertEquals(lamp.fixture() == LightFixture.MODERN_PENDANT, centred == null);
            }
            assertEquals(lamp.fixture() == LightFixture.MODERN_PENDANT ? 2 : 1,
                    rod.getOutlineShape(world, WALL).getBoundingBoxes().size());
        }
    }

    @Test
    void longBarAndIronHoopCanBePickedOutsideTheirOwnerCell() {
        var world = new Wall();
        for (var lamp : Oikos.LIGHTS) {
            boolean bar = lamp.fixture() == LightFixture.MODERN_PENDANT;
            if (!bar && lamp.fixture() != LightFixture.GOTHIC_PENDANT) continue;
            for (var part : List.of(Part.SINGLE, Part.BOTTOM)) {
                for (var front : Direction.Type.HORIZONTAL) {
                    var state = lamp.getDefaultState().with(FACING, front).with(PART, part);
                    world.blocks.put(WALL, state);
                    for (int sign : new int[]{-1, 1}) {
                        var point = Vec3d.ofBottomCenter(WALL).add(0, (bar ? 17 : 9) / 64., 0)
                                .offset(front.rotateYClockwise(), sign * (bar ? 48 : 33) / 64.);
                        var end = point.offset(front, 1);
                        var miss = BlockHitResult.createMissed(end, front, BlockPos.ofFloored(end));
                        var hit = DoorTargeting.pick(world, point.offset(front, -1), miss, null);
                        assertEquals(HitResult.Type.BLOCK, hit.getType());
                        assertEquals(WALL, hit.getBlockPos());
                        assertSame(hit, DoorTargeting.interactionHit(world, hit));
                    }
                }
            }
        }
    }

    private static final class Wall implements BlockView {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();
        public int getBottomY() { return -64; }
        public int getHeight() { return 384; }
        public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.getDefaultState()); }
    }
}
