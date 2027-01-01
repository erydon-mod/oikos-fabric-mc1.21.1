package com.oliver.oikos;

import com.oliver.oikos.client.DoorTargeting;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.Identifier;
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

import static com.oliver.oikos.SwitchBlock.*;
import static org.junit.jupiter.api.Assertions.*;

class SwitchBlockTest {
    private static final net.minecraft.registry.DynamicRegistryManager REGISTRIES = net.minecraft.registry.DynamicRegistryManager.EMPTY;
    private static final net.minecraft.world.World WORLD = org.mockito.Mockito.mock(net.minecraft.world.World.class);
    private static final BlockPos WALL = new BlockPos(-16, 71, 15);

    @BeforeAll
    static void register() {
        BookshelfBlockTest.registerFurniture();
        org.mockito.Mockito.when(WORLD.getRegistryManager()).thenReturn(REGISTRIES);
    }

    @Test
    void plateOwnsItsDataAcrossMechanicalClicksAndOnlyBroadcastsItsLabel() {
        var data = new SwitchData("Evening reading", List.of(WALL.up(), WALL.south()), Identifier.of("overworld"));
        assertEquals(List.of("georgian", "gothic", "modern"), Oikos.SWITCHES.stream().map(SwitchBlock::style).toList());
        for (var block : Oikos.SWITCHES) {
            var item = assertInstanceOf(SwitchItem.class, block.asItem());
            assertEquals(1, item.getMaxCount());
            var state = block.getDefaultState();
            assertFalse(state.get(PRESSED));
            assertTrue(state.hasBlockEntity());
            var plate = block.createBlockEntity(WALL, state);
            assertSame(Oikos.SWITCH_ENTITY, plate.getType());
            assertNull(plate.data());
            plate.setData(data);
            var packet = plate.toInitialChunkDataNbt(REGISTRIES);
            assertEquals(java.util.Set.of("Label0"), packet.getKeys());
            assertEquals(data.name(), packet.getString("Label0"));
            plate.setWorld(WORLD);
            assertEquals(packet, plate.toUpdatePacket().getNbt());
            var after = block.createBlockEntity(WALL, state.cycle(PRESSED));
            after.readNbt(plate.createNbt(REGISTRIES), REGISTRIES);
            assertEquals(data, after.data());
            var stack = item.getDefaultStack();
            after.data().write(stack);
            assertEquals(data, SwitchData.read(stack));
            assertEquals(data.name(), stack.getName().getString());
            after.readNbt(new NbtCompound(), REGISTRIES);
            assertNull(after.data());
        }
    }

    @Test
    void expandingAnOldPlateKeepsEachCircuitSeparateOnSaveSyncRenameAndDrop() {
        var block = Oikos.SWITCHES.get(0);
        var state = block.getDefaultState();
        var plate = block.createBlockEntity(WALL, state);
        var old = new NbtCompound();
        var dimension = Identifier.of("overworld");
        var original = new SwitchData("Wine", List.of(WALL.up()), dimension);
        old.put("Circuit", original.toNbt());
        plate.readNbt(old, REGISTRIES);
        assertEquals(1, state.get(COUNT));
        assertEquals(original, plate.data());
        for (int i = 1; i < 4; i++) {
            state = state.with(COUNT, i + 1);
            plate.setData(i, new SwitchData("Lamp " + i, List.of(WALL.east(i)), dimension));
        }
        var restored = block.createBlockEntity(WALL, state);
        restored.readNbt(plate.createNbt(REGISTRIES), REGISTRIES);
        var replacement = new SwitchData("Lanterns", List.of(WALL.west()), dimension);
        restored.setData(2, replacement);
        var client = block.createBlockEntity(WALL, state);
        restored.setWorld(WORLD);
        client.readNbt(restored.toUpdatePacket().getNbt(), REGISTRIES);
        var drops = block.unpack(state, restored, List.of(block.asItem().getDefaultStack()));
        assertEquals(4, drops.size());
        assertTrue(block.unpack(state, restored, List.of()).isEmpty());
        for (int i = 0; i < 4; i++) {
            var expected = i == 2 ? replacement : plate.data(i);
            assertEquals(expected, restored.data(i));
            assertEquals(expected, SwitchData.read(drops.get(i)));
            assertEquals(expected.name(), client.label(i));
            assertNull(client.data(i));
        }
    }

    @Test
    void eitherTheSwitchOrItsPlaqueSelectsTheSameCircuitOnEveryWallFace() {
        var world = new Wall();
        for (var front : Direction.Type.HORIZONTAL) for (var block : Oikos.SWITCHES) {
            var pos = WALL.offset(front);
            for (int count = 1; count <= 4; count++) {
                var state = block.getDefaultState().with(FACING, front).with(COUNT, count);
                world.blocks.put(pos, state);
                for (var wall : List.of(Blocks.STONE.getDefaultState(),
                        Oikos.PANELLING.get(0).getDefaultState().with(FACING, front).with(PanellingBlock.LAYERS, 1))) {
                    world.blocks.put(WALL, wall);
                    for (int i = 0; i < count; i++) for (float y : new float[]{0, SwitchLayout.LABEL_Y}) {
                        var centre = Vec3d.ofCenter(WALL)
                                .offset(front.rotateYCounterclockwise(), SwitchLayout.x(count, i)/64d)
                                .add(0, (SwitchLayout.y(count, i) + y)/64d, 0);
                        var ray = state.getOutlineShape(world, pos).raycast(centre.offset(front, 2),
                                centre.offset(front, -1), pos);
                        assertNotNull(ray);
                        var hit = DoorTargeting.interactionHit(world, ray);
                        assertEquals(i, SwitchLayout.pick(state, hit));
                    }
                }
                world.blocks.clear();
            }
        }
    }

    @Test
    void aSwitchOnEitherReturnOfACornerRemainsSeatedAndSelectable() {
        var base = Oikos.PANELLING.get(0).getDefaultState();
        var panel = PanellingBlock.withFaces(base, PanellingBlock.bit(Direction.NORTH) | PanellingBlock.bit(Direction.WEST));
        var world = new Wall();
        world.blocks.put(WALL, panel);
        for (var front : Direction.Type.HORIZONTAL) {
            var state = Oikos.SWITCHES.get(0).getDefaultState().with(FACING, front);
            var pos = WALL.offset(front);
            world.blocks.put(pos, state);
            assertSame(state, state.getStateForNeighborUpdate(front.getOpposite(), panel, null, pos, WALL));
            double inset = PictureLightBlock.inset(world, pos, state);
            assertEquals(front == Direction.SOUTH || front == Direction.EAST, inset >= .875);
            var eye = Vec3d.ofCenter(WALL).offset(front, 2);
            var end = Vec3d.ofCenter(WALL).offset(front, -1);
            var hit = panel.getOutlineShape(world, WALL).raycast(eye, end, WALL);
            assertNotNull(hit);
            assertEquals(pos, DoorTargeting.pick(world, eye, hit, null, 3).getBlockPos());
            world.blocks.remove(pos);
        }
    }

    @Test
    void targetTracksBothSidesOfEachPanelEvenWhenTheRayMissesTheOwnerCell() {
        var world = new Wall();
        var air = Blocks.AIR.getDefaultState();
        for (var block : Oikos.SWITCHES) for (var front : Direction.Type.HORIZONTAL) {
            var state = block.getDefaultState().with(FACING, front);
            var owner = WALL.offset(front);
            world.blocks.put(owner, state);
            assertTrue(state.getCollisionShape(world, owner).isEmpty());
            assertSame(state, state.getStateForNeighborUpdate(front, air, null, owner, owner.offset(front)));
            assertTrue(state.getStateForNeighborUpdate(front.getOpposite(), air, null, owner, WALL).isAir());
            for (var panel : Oikos.PANELLING) for (int layers = 1; layers <= 8; layers++) {
                for (var growth : List.of(front, front.getOpposite())) {
                    var backing = panel.getDefaultState().with(FACING, growth).with(PanellingBlock.LAYERS, layers);
                    world.blocks.put(WALL, backing);
                    assertSame(state, state.getStateForNeighborUpdate(front.getOpposite(), backing, null, owner, WALL));
                    var shape = state.getOutlineShape(world, owner);
                    assertSame(shape, state.cycle(PRESSED).getOutlineShape(world, owner));
                    double inset = PictureLightBlock.inset(world, owner, state);
                    assertTrue(inset > (front == growth ? 1 - layers/8.0 : 0));
                    var point = Vec3d.ofCenter(WALL).offset(front, .5 - inset + 1/64.);
                    assertTrue(shape.getBoundingBox().offset(owner).contains(point));
                    var across = front.rotateYClockwise();
                    var eye = point.offset(across, -1.5);
                    var end = point.offset(across, 1.5);
                    var miss = BlockHitResult.createMissed(end, across, BlockPos.ofFloored(end));
                    var hit = DoorTargeting.pick(world, eye, miss, null);
                    assertEquals(HitResult.Type.BLOCK, hit.getType());
                    assertEquals(owner, hit.getBlockPos());
                    assertEquals(WALL, BlockPos.ofFloored(hit.getPos()));
                    assertEquals(owner, BlockPos.ofFloored(DoorTargeting.interactionHit(world, hit).getPos()));

                    // The flat panel outline is in front of a recessed rocker.
                    // The pick must reach the real plate from this face only.
                    var outside = point.offset(front, 2);
                    var through = point.offset(front, -2);
                    var panelBox = backing.getOutlineShape(world, WALL);
                    var wallHit = panelBox.raycast(outside, through, WALL);
                    var picked = DoorTargeting.pick(world, outside, wallHit, null, 3);
                    assertEquals(owner, picked.getBlockPos());
                    var expected = shape.raycast(outside, through, owner);
                    assertNotNull(expected);
                    assertEquals(0, expected.getPos().distanceTo(picked.getPos()), 1e-6);
                    assertEquals(owner, BlockPos.ofFloored(DoorTargeting.interactionHit(world, picked).getPos()));
                    var reverse = panelBox.raycast(through, outside, WALL);
                    assertEquals(WALL, DoorTargeting.pick(world, through, reverse, null, 3).getBlockPos());
                    double reach = outside.distanceTo(wallHit.getPos()) + .001;
                    if (outside.distanceTo(picked.getPos()) > reach) {
                        assertEquals(WALL, DoorTargeting.pick(world, outside, wallHit, null, reach).getBlockPos());
                    }
                }
            }
            world.blocks.clear();
        }
    }

    @Test
    void raisedBlindsKeepTheLiveHeadrailWhileCollisionAndOpacityStayCached() {
        var world = new Wall();
        var blind = Oikos.JOINERY.get("walnut_blinds").getDefaultState();
        var raised = blind.with(BlindBlock.POSITION, BlindBlock.Position.RAISED);
        assertFalse(raised.getOutlineShape(world, WALL).isEmpty());
        world.blocks.put(WALL.up(), raised);
        assertTrue(raised.getOutlineShape(world, WALL).isEmpty());
        assertTrue(raised.getCollisionShape(world, WALL).isEmpty());
        assertFalse(blind.getCollisionShape(world, WALL).isEmpty());
        assertEquals(0, raised.getOpacity(world, WALL));
        assertEquals(15, blind.getOpacity(world, WALL));
        world.blocks.clear();
        assertFalse(raised.getOutlineShape(world, WALL).isEmpty());
    }

    @Test
    void surveyStopsAtClosedDoorsAndThinPartitionsButSeesThroughOpenDoors() {
        var world = new Wall();
        var eye = WALL.north(3);
        var lamp = WALL.south(4);
        // Extend the partition to the survey radius, leaving just the test doorway.
        for (int x = -SwitchSurvey.RADIUS; x <= SwitchSurvey.RADIUS; x++)
            world.blocks.put(WALL.east(x), Blocks.STONE.getDefaultState());
        world.blocks.put(eye, Oikos.GEORGIAN_PICTURE_LIGHT.getDefaultState());
        world.blocks.put(lamp, Oikos.GEORGIAN_PICTURE_LIGHT.getDefaultState());
        var door = net.minecraft.registry.Registries.BLOCK.get(Identifier.of("oikos", "oak_leather_bookshelf_door"))
                .getDefaultState();
        for (var state : List.of(door, Blocks.GLASS_PANE.getDefaultState(), Blocks.GLASS.getDefaultState(),
                Oikos.CABINETS.get(0).getDefaultState(), Oikos.PANELLING.get(0).getDefaultState(),
                Oikos.COFFERS.get(0).getDefaultState(), Blocks.OAK_PLANKS.getDefaultState())) {
            world.blocks.put(WALL, state);
            assertTrue(SwitchSurvey.room(world, eye.down()).blocks().contains(WALL));
            assertFalse(SwitchSurvey.room(world, eye.down()).blocks().contains(lamp));
            assertFalse(SwitchSurvey.room(world, lamp.down()).blocks().contains(eye));
        }
        world.blocks.put(WALL, door.with(BookshelfDoorBlock.OPEN, true));
        assertTrue(SwitchSurvey.room(world, eye.down()).blocks().contains(lamp));
        for (var panel : Oikos.PANEL_DOORS) {
            world.blocks.put(WALL, panel.getDefaultState());
            assertFalse(SwitchSurvey.room(world, eye.down()).blocks().contains(lamp));
            world.blocks.put(WALL, panel.getDefaultState().with(BookshelfDoorBlock.OPEN, true));
            assertTrue(SwitchSurvey.room(world, eye.down()).blocks().contains(lamp));
        }
        world.blocks.put(WALL, Oikos.SWITCHES.get(0).getDefaultState());
        assertTrue(SwitchSurvey.room(world, lamp.down()).blocks().contains(eye));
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
