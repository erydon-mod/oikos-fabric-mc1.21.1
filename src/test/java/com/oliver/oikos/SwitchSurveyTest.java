package com.oliver.oikos;

import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.Properties;
import net.minecraft.state.property.Property;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SwitchSurveyTest {
    private static BlockState layer, vault, lantern;

    private static BlockState partial(String id, Property<?>... properties) {
        var block = new Block(AbstractBlock.Settings.create().nonOpaque()) {
            @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
                builder.add(properties);
            }
            @Override public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
                return createCuboidShape(0, 0, 0, 2, 16, 16);
            }
        };
        return Registry.register(Registries.BLOCK, Identifier.of(id), block).getDefaultState();
    }

    @BeforeAll static void register() {
        BookshelfBlockTest.registerFurniture();
        layer = partial("erydon:survey_layer_vertical", Properties.LAYERS);
        vault = partial("erydon:survey_slope_shallow_lower", Properties.BLOCK_HALF)
                .with(Properties.BLOCK_HALF, net.minecraft.block.enums.BlockHalf.TOP);
        lantern = partial("daedalon:survey_lantern", Properties.LIT).with(Properties.LIT, true);
    }

    private static class Scene implements BlockView, SwitchLights.Access {
        final Map<BlockPos,BlockState> blocks = new HashMap<>();
        int reads;
        public int getHeight() { return 384; }
        public int getBottomY() { return -64; }
        public BlockEntity getBlockEntity(BlockPos pos) { throw new AssertionError(); }
        public FluidState getFluidState(BlockPos pos) { throw new AssertionError(); }
        public boolean loaded(BlockPos pos) { return !isOutOfHeightLimit(pos); }
        public BlockState getBlockState(BlockPos pos) {
            assertTrue(loaded(pos));
            reads++;
            return blocks.getOrDefault(pos, Blocks.AIR.getDefaultState());
        }
        public BlockState state(BlockPos pos) { return getBlockState(pos); }
        public boolean permitted(BlockPos pos) { throw new AssertionError(); }
        public boolean set(BlockPos pos, BlockState state) { throw new AssertionError(); }
    }

    @Test void seesEveryBayOfAVaultedCellarWithoutTheSurroundingGallery() {
        var scene = new Scene();
        var racks = new HashSet<BlockPos>();
        var lamps = new HashSet<BlockPos>();
        var floor = new HashSet<BlockPos>();
        var rack = Oikos.WINE_RACKS.get("ebony_wine_rack").getDefaultState();
        for (int x = -4; x <= 4; x++) for (int z = -8; z <= 8; z++) {
            var foot = new BlockPos(x, 0, z);
            floor.add(foot.down());
            scene.blocks.put(foot.down(), Blocks.OAK_PLANKS.getDefaultState());
            boolean pillar = x%4 == 0 && z%4 == 0;
            boolean eastWest = Math.abs(x) == 4, northSouth = Math.abs(z) == 8;
            if (pillar) {
                for (int i = 0; i < 5; i++) scene.blocks.put(foot.up(i), Blocks.STONE.getDefaultState());
            } else if (eastWest || northSouth) {
                var face = eastWest ? x > 0 ? Direction.WEST : Direction.EAST : z > 0 ? Direction.NORTH : Direction.SOUTH;
                for (int i = 0; i < 3; i++) {
                    var p = foot.up(i);
                    racks.add(p);
                    scene.blocks.put(p, rack.with(WineRackBlock.FACING, face));
                    scene.blocks.put(p.offset(face.getOpposite()), layer);
                }
                scene.blocks.put(foot.up(4).offset(face.getOpposite(), 2), lantern);
            }
            if (Math.abs(x) == 2 && Math.abs(z)%4 == 2) {
                lamps.add(foot.up(4));
                scene.blocks.put(foot.up(4), lantern);
            }
            scene.blocks.put(foot.up(5), vault);
            scene.blocks.put(foot.up(6), lantern);
        }
        // A chain hole in one vault leaves the other ceilings unchanged.
        scene.blocks.remove(new BlockPos(2, 5, 2));
        scene.blocks.put(new BlockPos(2, 6, 2), Blocks.STONE.getDefaultState());
        scene.blocks.put(new BlockPos(0, 5, 0), Blocks.STONE.getDefaultState());
        var player = new BlockPos(1, 0, 2);
        var room = SwitchSurvey.room(scene, player);
        var switches = SwitchSurvey.room(scene, player, true);
        var devices = SwitchSurvey.devices(switches, p -> SwitchLights.resolve(scene, p));
        assertEquals(153, floor.size());
        assertTrue(room.blocks().containsAll(floor));
        assertEquals(108, racks.size());
        assertTrue(room.blocks().containsAll(racks));
        assertTrue(room.blocks().containsAll(lamps));
        assertTrue(room.blocks().stream().noneMatch(p -> p.getY() >= 5));
        assertEquals(108 + 8, switches.blocks().size());
        assertEquals(12 + 8, devices.size());
        assertTrue(devices.values().containsAll(lamps));
        assertTrue(room.blocks().containsAll(devices.values()));
        for (var p : racks) assertFalse(room.cut(p, 15));
        assertFalse(room.cut(new BlockPos(0, 1, 0), 15), "interior pier");
        var east = new BlockPos(5, 1, 1);
        assertTrue(room.cut(east, SwitchSurvey.EAST));
        assertFalse(room.cut(east, SwitchSurvey.WEST));
        assertFalse(room.cut(east, 0));
    }

    @Test void ceilingCutawayKeepsTheSpotlightAndOmitsTheFloorAbove() {
        var cover = partial("erydon:cover_survey_gloss", Properties.FACING).with(Properties.FACING, Direction.UP);
        var coffer = partial("erydon:ceiling_coffered_georgian_survey", Properties.WATERLOGGED);
        var wood = Oikos.POLISHED.get("oak_polished_layer").getDefaultState().with(WoodLayerBlock.TOP, true);
        var spot = Oikos.LIGHTS.stream().filter(l -> l.fixture().spotlight()).findFirst().orElseThrow();
        var foot = BlockPos.ORIGIN;
        for (var ceiling : java.util.List.of(cover, coffer, wood)) {
            var scene = new Scene();
            scene.blocks.put(foot.down(), Blocks.OAK_PLANKS.getDefaultState());
            scene.blocks.put(foot.up(3), spot.getDefaultState());
            scene.blocks.put(foot.up(4), ceiling);
            scene.blocks.put(foot.up(5), lantern);
            var room = SwitchSurvey.room(scene, foot);
            assertTrue(room.blocks().contains(foot.down()));
            assertTrue(room.blocks().contains(foot.up(3)));
            assertFalse(room.blocks().contains(foot.up(4)));
            assertFalse(room.blocks().contains(foot.up(5)));
            assertEquals(java.util.List.of(foot.up(3)), SwitchSurvey.room(scene, foot, true).blocks());
        }
    }

    @Test void theSurveyIsBoundedEvenOutdoorsAndStopsAtAClosedDoor() {
        var scene = new Scene();
        var origin = BlockPos.ORIGIN;
        scene.blocks.put(origin.down(), Blocks.STONE.getDefaultState());
        for (int i = -18; i <= 18; i++) scene.blocks.put(origin.up().east(2).south(i), layer);
        var entrance = origin.east(2).up();
        var door = Blocks.OAK_DOOR.getDefaultState();
        scene.blocks.put(entrance, door);
        var beyond = origin.east(3);
        var far = origin.west(18);
        for (var p : java.util.List.of(beyond, far, far.west())) scene.blocks.put(p, lantern);
        var closed = SwitchSurvey.room(scene, origin);
        assertFalse(closed.blocks().contains(beyond));
        assertTrue(closed.blocks().contains(far));
        assertFalse(closed.blocks().contains(far.west()));
        scene.blocks.put(entrance, door.with(Properties.OPEN, true));
        scene.reads = 0;
        assertTrue(SwitchSurvey.room(scene, origin).blocks().contains(beyond));
        assertTrue(scene.reads < 13_000, "fixed radius and height, independent of sight line length");
    }
}
