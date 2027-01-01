package com.oliver.oikos;

import com.oliver.oikos.client.BreakParticles;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.EmptyBlockView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BreakParticlesTest {
    @BeforeAll
    static void register() {
        BookshelfBlockTest.registerFurniture();
    }

    @Test
    void onlyFurnitureGetsOneBudgetRegardlessOfPose() {
        assertFalse(BreakParticles.handles(Blocks.STONE.getDefaultState()));
        assertFalse(BreakParticles.handles(Blocks.BOOKSHELF.getDefaultState()));
        for (var id : Registries.BLOCK.getIds()) {
            if (!id.getNamespace().equals("oikos")) continue;
            var block = Registries.BLOCK.get(id);
            for (var state : block.getStateManager().getStates()) {
                assertTrue(BreakParticles.handles(state), state::toString);
                var outline = state.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
                int count = count(state, outline);
                if (block instanceof JoineryBlock && outline.isEmpty()) {
                    assertEquals(0, count, state::toString);
                    continue;
                }
                boolean paired = block instanceof ChairBlock || block instanceof DressingTableBlock
                        || block instanceof BathroomBlock && BathroomBlock.isPaired(state);
                assertTrue(count > 0 && count <= (paired ? 8 : 16), state::toString);
            }
        }
    }

    @Test
    void emptyAndHighlyFragmentedOutlinesRespectTheSameLimit() {
        var state = Oikos.TABLES.get(0).getDefaultState();
        assertEquals(0, count(state, VoxelShapes.empty()));
        assertEquals(16, count(state, VoxelShapes.fullCube()));
        var shape = VoxelShapes.empty();
        for (int i = 0; i < 32; i++) {
            double x = (i % 8) / 8.0, z = (i / 8) / 4.0;
            shape = VoxelShapes.union(shape, VoxelShapes.cuboid(x, 0, z, x + .0625, 1, z + .125));
        }
        assertEquals(32, shape.getBoundingBoxes().size());
        assertEquals(16, count(state, shape));
    }

    @Test
    void thinOffsetOutlinesKeepTheirPositionAndVanillaOutwardVelocities() {
        var panel = Oikos.PANELLING.get(0).getDefaultState();
        var shape = VoxelShapes.cuboid(.875, .25, -.125, 1, .75, .875);
        var bounds = shape.getBoundingBox();
        BreakParticles.emit(panel, shape, (x, y, z, vx, vy, vz) -> {
            assertTrue(bounds.contains(x, y, z));
            assertEquals((x - bounds.minX) / bounds.getLengthX() - .5, vx);
            assertEquals((y - bounds.minY) / bounds.getLengthY() - .5, vy);
            assertEquals((z - bounds.minZ) / bounds.getLengthZ() - .5, vz);
        });
    }

    private static int count(BlockState state, VoxelShape shape) {
        int[] count = {0};
        BreakParticles.emit(state, shape, (x, y, z, vx, vy, vz) -> count[0]++);
        return count[0];
    }
}
