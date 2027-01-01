package com.oliver.oikos;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.test.GameTest;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.test.TestContext;
import net.minecraft.block.HorizontalFacingBlock;

/** Exercise the production lookup on the server thread without forcing chunks or editing terrain. */
public final class BathTapGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void unloadedEdge(TestContext test) {
        var world = test.getWorld();
        var chunks = world.getChunkManager();
        var start = test.getAbsolutePos(new BlockPos(1, 1, 1));
        int x = start.getX() >> 4;
        int z = start.getZ() >> 4;
        if (chunks.getWorldChunk(x, z) == null) throw new AssertionError("Missing GameTest chunk");
        for (int i = 0; i < 256 && chunks.getWorldChunk(x + 1, z) != null; i++) x++;
        if (chunks.getWorldChunk(x + 1, z) != null) throw new AssertionError("No unloaded edge");
        var edge = new BlockPos(16 * x + 15, start.getY(), start.getZ());
        var state = Oikos.BATHROOMS.stream().filter(b -> b.fixture() == BathroomBlock.Fixture.BATH)
                .findFirst().orElseThrow().getDefaultState().with(HorizontalFacingBlock.FACING, Direction.NORTH);
        long before = System.nanoTime();
        for (int i = 0; i < 256; i++) {
            if (BathroomBlock.BathTap.at(world, edge, state) != BathroomBlock.BathTap.CENTRE) {
                throw new AssertionError("Unexpected tap over a missing neighbour");
            }
        }
        long elapsed = System.nanoTime() - before;
        if (chunks.getWorldChunk(x + 1, z) != null) throw new AssertionError("Tap loaded a neighbour");
        System.out.println("256 Oikos bath tap edge lookups took " + elapsed + " ns");
        if (elapsed > 2_000_000_000L) throw new AssertionError("Tap stalled the server thread");
        test.complete();
    }
}
