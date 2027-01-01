package com.oliver.oikos;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.EmptyBlockView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FurnitureBoxBudgetTest {
    private static final int MAX_BOXES = 50;
    private final Set<VoxelShape> checked = Collections.newSetFromMap(new IdentityHashMap<>());

    @BeforeAll static void register() { BookshelfBlockTest.registerFurniture(); }

    private void check(BlockState state, VoxelShape shape, String use) {
        // Shared shapes only need one merged-box enumeration across finishes and poses.
        if (!checked.add(shape)) return;
        int count = shape.getBoundingBoxes().size();
        assertTrue(count <= MAX_BOXES, () -> state + " " + use + " has " + count + " boxes");
    }

    @Test void registeredFurnitureFitsTheBudget() {
        for (var block : Registries.BLOCK) {
            // Joinery is checked by section and facing in its own test.
            if (block instanceof JoineryBlock || !Oikos.MOD_ID.equals(Registries.BLOCK.getId(block).getNamespace())) continue;
            for (var state : block.getStateManager().getStates()) {
                check(state, state.getCollisionShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN), "collision");
                check(state, state.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN), "outline");
            }
        }
        assertFalse(checked.isEmpty());
    }

    @Test void connectedRailingsFitTheBudget() {
        // A lone post misses the most expensive shapes. Check both widths,
        // same-level and descending arms, with and without the junction pier.
        var world = new Neighbours();
        var pos = new BlockPos(-16, 64, 15);
        for (boolean timber : new boolean[]{false, true}) {
            var rail = Oikos.RAILINGS.stream().filter(r -> r.timber() == timber).findFirst().orElseThrow();
            for (var spacing : new RailingBlock.Spacing[]{RailingBlock.Spacing.NONE, RailingBlock.Spacing.JOINTS_ONLY}) {
                var state = rail.getDefaultState().with(RailingBlock.SPACING, spacing);
                for (var profile : new RailingBlock.Profile[]{RailingBlock.Profile.FLAT, RailingBlock.Profile.LAYER_1}) {
                    if (timber && profile != RailingBlock.Profile.FLAT) continue;
                    var neighbour = state.with(RailingBlock.PROFILE, profile);
                    // Straight, diagonal, four oblique and eight oblique branches.
                    for (int mask : new int[]{0xf, 0xf0, 0xf00, 0xff00}) {
                        world.cells.clear();
                        world.cells.put(pos, state);
                        for (int arm = 0; arm < 16; arm++) {
                            if ((mask & (1 << arm)) != 0) {
                                world.cells.put(pos.add(RailingBlock.dx(arm), 0, RailingBlock.dz(arm)), neighbour);
                            }
                        }
                        check(state, state.getCollisionShape(world, pos), "rail collision " + mask);
                        check(state, state.getOutlineShape(world, pos), "rail outline " + mask);
                    }
                }
            }
        }
    }

    private static final class Neighbours implements BlockView {
        final Map<BlockPos, BlockState> cells = new HashMap<>();
        public int getBottomY() { return -64; }
        public int getHeight() { return 384; }
        public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        public BlockState getBlockState(BlockPos pos) { return cells.getOrDefault(pos, Blocks.AIR.getDefaultState()); }
    }
}
