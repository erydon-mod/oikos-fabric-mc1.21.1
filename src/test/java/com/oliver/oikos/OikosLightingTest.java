package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;
import net.minecraft.world.EmptyBlockView;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OikosLightingTest {
    private static final BlockPos CHUNK_CORNER = new BlockPos(-16, 64, 15);

    @BeforeAll
    static void register() {
        BookshelfBlockTest.registerFurniture();
    }

    @Test
    void pictureLightsPassLightWithoutLookingUpTheirBackingPanel() {
        for (BlockState state : Oikos.GEORGIAN_PICTURE_LIGHT.getStateManager().getStates()) {
            BlockView view = new NoChunkReads(state);
            assertEquals(0, state.getOpacity(view, CHUNK_CORNER), state::toString);
            assertTrue(state.isTransparent(view, CHUNK_CORNER), state::toString);
            for (Direction side : Direction.values()) {
                assertTrue(state.getCullingFace(view, CHUNK_CORNER, side).isEmpty(), state::toString);
            }
        }
    }

    @Test
    void partialBlocksKeepTheirOriginalLightTransmission() {
        for (var id : Registries.BLOCK.getIds()) {
            if (!Oikos.MOD_ID.equals(id.getNamespace())) continue;
            var block = Registries.BLOCK.get(id);
            if (!(block instanceof PictureLightBlock || block instanceof MirrorBlock
                    || block instanceof SwitchBlock || block instanceof CorniceBlock
                    || block instanceof ChairBlock || block instanceof TableBlock || block instanceof BathroomBlock
                    || block instanceof JoineryBlock || block instanceof BedsideBlock
                    || block instanceof DressingTableBlock || block instanceof FourPosterBedBlock
                    || block instanceof CofferedCeilingBlock)) continue;
            for (BlockState state : block.getStateManager().getStates()) {
                var original = state.getOutlineShape(EmptyBlockView.INSTANCE, CHUNK_CORNER);
                var view = new NoChunkReads(state);
                assertEquals(!Block.isShapeFullCube(original) && state.getFluidState().isEmpty(),
                        state.isTransparent(view, CHUNK_CORNER), state::toString);
                assertEquals(block instanceof CofferedCeilingBlock && state.get(CofferedCeilingBlock.LAYERS) == 8
                                ? view.getMaxLightLevel() : 0,
                        state.getOpacity(view, CHUNK_CORNER), state::toString);
            }
        }
    }

    @Test
    void lightingNeverReadsChunksForAnyRegisteredOikosState() {
        int checked = 0;
        for (var id : Registries.BLOCK.getIds()) {
            if (!Oikos.MOD_ID.equals(id.getNamespace())) continue;
            for (BlockState state : Registries.BLOCK.get(id).getStateManager().getStates()) {
                BlockView view = new NoChunkReads(state);
                int opacity = state.getOpacity(view, CHUNK_CORNER);
                assertTrue(opacity >= 0 && opacity <= view.getMaxLightLevel(), state::toString);
                state.isTransparent(view, CHUNK_CORNER);

                // Starlight checks faces directly at chunk edges. Vanilla skips
                // non-opaque blocks before reaching this path, so exercise both.
                assertNotNull(state.getCullingShape(view, CHUNK_CORNER), state::toString);
                for (Direction side : Direction.values()) {
                    assertNotNull(state.getCullingFace(view, CHUNK_CORNER, side), state::toString);
                    assertNotNull(ChunkLightProvider.getOpaqueShape(view, CHUNK_CORNER, state, side),
                            state::toString);
                }
                checked++;
            }
        }
        assertTrue(checked > 0, "No Oikos block states were registered");
        System.out.println("Checked lighting without chunk reads for " + checked + " Oikos states");
    }

    // Even a read returning air can wait for a chunk that is itself waiting for lighting.
    private record NoChunkReads(BlockState source) implements BlockView {
        @Override
        public int getBottomY() {
            return -64;
        }

        @Override
        public int getHeight() {
            return 384;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            throw unexpectedRead("block state", pos);
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            throw unexpectedRead("fluid state", pos);
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            throw unexpectedRead("block entity", pos);
        }

        private AssertionError unexpectedRead(String kind, BlockPos pos) {
            return new AssertionError("Lighting " + source + " at " + CHUNK_CORNER
                    + " requested " + kind + " at " + pos);
        }
    }
}
