package com.oliver.oikos.client;

import com.oliver.oikos.LightFixture;
import com.oliver.oikos.Oikos;
import com.oliver.oikos.PictureLightBlock;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.oliver.oikos.client.PictureLightingTest.shadowMax;
import static com.oliver.oikos.client.PictureLightingTest.shadowMin;
import static org.junit.jupiter.api.Assertions.*;

class CorniceLightingTest {
    private static BlockState large, small;

    @BeforeAll
    static void prepare() {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        if (!Registries.ITEM_GROUP.containsId(Identifier.of("oikos", "furniture"))) new Oikos().onInitialize();
        large = corner("glacium_cornice_large", new int[][]{{4, 0, 10}, {6, 10, 14}, {8, 14, 16}});
        small = corner("glacium_aged_tiled_cornice_small", new int[][]{{1, 10, 13}, {2, 13, 15}, {3, 15, 16}});
    }

    // Mirror the optional mod's south-west corner. Each course projects
    // beyond the wall by the same distance as its depth.
    private static BlockState corner(String name, int[][] courses) {
        var block = new Block(AbstractBlock.Settings.create().nonOpaque()) {
            @Override public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
                var shape = VoxelShapes.empty();
                for (int[] course : courses) {
                    int d = course[0], y = course[1], top = course[2];
                    shape = VoxelShapes.union(shape,
                            createCuboidShape(-d, y, 16-d, 16+d, top, 16),
                            createCuboidShape(0, y, -d, d, top, 16+d));
                }
                return shape.simplify();
            }
        };
        return Registry.register(Registries.BLOCK, Identifier.of("themelios", name), block).getDefaultState();
    }

    @Test
    void flushLightReachesTheOakBesideTheStoneButCannotShineThroughTheReturn() {
        var scene = new RailingSectionsTest.Scene();
        var pos = new BlockPos(2, 4, 0);
        scene.cells.put(pos, large);
        var light = Oikos.LIGHTS.stream().filter(b -> b.fixture() == LightFixture.MODERN_FLUSH)
                .findFirst().orElseThrow().getDefaultState().cycle(PictureLightBlock.SIZE);
        var lamp = PictureLighting.describe(scene, new BlockPos(-1, 3, 1), light);
        var oak = new Vec3d(1.6, 4 + 3d/16, .5);
        var stone = new Vec3d(1.86, oak.y, .87);
        assertTrue(lamp.origin().distanceTo(oak) < lamp.optics().y);
        assertTrue(large.getCollisionShape(scene, pos).getBoundingBox().offset(pos)
                .raycast(lamp.origin(), oak).isPresent(), "The old envelope falsely shaded the oak");
        var shadows = PictureLighting.shadows(scene, lamp.origin(), Direction.EAST,
                LightFixture.MODERN_FLUSH, lamp.bounds(), .5);
        assertFalse(blocked(shadows, oak.subtract(lamp.origin())));
        assertTrue(blocked(shadows, stone.subtract(lamp.origin())));
    }

    @Test
    void smallCorniceLeavesItsLowerCornerOpenEvenWhenTheOwnerIsOutsideTheBeam() {
        var scene = new RailingSectionsTest.Scene();
        scene.cells.put(BlockPos.ORIGIN, small);
        var source = new Vec3d(-1, .72, .975);
        var beam = new Box(-1, .65, .25, -.01, .99, 1);
        var shadows = PictureLighting.shadows(scene, source, Direction.EAST, LightFixture.GEORGIAN_TABLE, beam, .5);
        assertFalse(blocked(shadows, new Vec3d(-.03, .72, .5).subtract(source)));
        assertTrue(blocked(shadows, new Vec3d(-.03, .72, .975).subtract(source)));
    }

    // Read both inline and overflow records after clipping, merging and packing.
    private static boolean blocked(PictureLighting.Shadows s, Vec3d ray) {
        for (int group = -1; group < s.extra().length / 12; group++) {
            for (int lane = 0; lane < 4; lane++) {
                int i = group * 12 + lane;
                float x = group < 0 ? s.data().get(1, lane) : s.extra()[i];
                if (x == 0) continue;
                float y = group < 0 ? s.data().get(2, lane) : s.extra()[i+4];
                float z = group < 0 ? s.data().get(3, lane) : s.extra()[i+8];
                if (new Box(shadowMin(x), shadowMin(y), shadowMin(z), shadowMax(x), shadowMax(y), shadowMax(z))
                        .raycast(Vec3d.ZERO, ray).isPresent()) return true;
            }
        }
        return false;
    }
}
