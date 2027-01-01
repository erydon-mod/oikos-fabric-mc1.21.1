package com.oliver.oikos;

import net.minecraft.block.Blocks;
import net.minecraft.block.HorizontalFacingBlock;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerChunkManager;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.chunk.WorldChunk;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static com.oliver.oikos.BathroomBlock.BathTap;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BathTapBoundaryTest {
    @BeforeAll static void register() { BookshelfBlockTest.registerFurniture(); }

    @Test void aTapAtTheChunkEdgeCannotWaitForTheMissingNeighbour() {
        var world = mock(ServerWorld.class);
        var server = mock(MinecraftServer.class);
        var chunks = mock(ServerChunkManager.class);
        var loaded = mock(WorldChunk.class);
        var origin = new BlockPos(15, 63, 0);
        var state = Oikos.BATHROOMS.stream().filter(b -> b.fixture() == BathroomBlock.Fixture.BATH)
                .findFirst().orElseThrow().getDefaultState().with(HorizontalFacingBlock.FACING, Direction.NORTH);
        when(world.getServer()).thenReturn(server);
        when(world.isInBuildLimit(any(BlockPos.class))).thenReturn(true);
        when(world.getChunkManager()).thenReturn(chunks);
        when(server.isOnThread()).thenReturn(true);
        when(chunks.getWorldChunk(0, 0)).thenReturn(loaded);
        when(loaded.getBlockState(any(BlockPos.class))).thenReturn(Blocks.AIR.getDefaultState());
        assertTimeout(Duration.ofSeconds(2), () -> assertEquals(BathTap.CENTRE, BathTap.at(world, origin, state)));
        verify(chunks).getWorldChunk(1, 0);
        verify(chunks).getWorldChunk(0, 0);
        when(server.isOnThread()).thenReturn(false);
        assertTimeout(Duration.ofSeconds(2), () -> assertEquals(BathTap.CENTRE, BathTap.at(world, origin, state)));
        verifyNoMoreInteractions(chunks);
        verify(world, never()).getBlockState(any(BlockPos.class));
    }
}
