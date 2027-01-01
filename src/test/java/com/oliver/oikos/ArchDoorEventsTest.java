package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.PalettedContainer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static net.minecraft.block.HorizontalFacingBlock.FACING;
import static org.junit.jupiter.api.Assertions.*;

class ArchDoorEventsTest {
    @BeforeAll static void register() { BookshelfBlockTest.registerFurniture(); }

    @Test void changesReachBothFacesAndThePerimeterButNoUnrelatedPlanes() {
        var events = new ArchDoorEvents();
        var pos = new BlockPos(-16, 64, 15);
        var arch = Oikos.JOINERY.get("oak_gothic_arch").getDefaultState();
        var door = Oikos.PANEL_DOORS.get(0).getDefaultState();
        assertTrue(ArchDoorEvents.relevant(arch));
        assertTrue(ArchDoorEvents.relevant(door));
        assertFalse(ArchDoorEvents.relevant(Oikos.JOINERY.get("oak_gothic_alcove").getDefaultState()));
        assertFalse(ArchDoorEvents.relevant(Blocks.STONE.getDefaultState()));
        for (var front : Direction.Type.HORIZONTAL) {
            events.mark(pos, arch.with(FACING, front), null);
            events.mark(pos, arch.with(FACING, front.getOpposite()), null);
            var both = events.takeSeeds().keySet();
            assertEquals(10, both.size());
            for (var side : new Direction[]{front, front.getOpposite()}) {
                var at = pos.offset(side);
                var mutable = at.mutableCopy();
                var player = new UUID(1, 2);
                events.mark(mutable, door.with(FACING, side), null);
                events.mark(mutable, door.with(FACING, side), player);
                events.mark(mutable, door.with(FACING, side), null);
                mutable.set(BlockPos.ORIGIN);
                var plane = events.takeSeeds();
                assertEquals(Set.of(at, at.up(), at.down(), at.offset(front.rotateYClockwise()),
                        at.offset(front.rotateYCounterclockwise())), plane.keySet());
                assertTrue(both.containsAll(plane.keySet()));
                assertTrue(plane.values().stream().allMatch(player::equals));
            }
        }
        assertTrue(events.takeSeeds().isEmpty());
    }

    @Test void loadScanFindsOnlySavedPanelsIncludingFittedOnesAtChunkEdges() {
        var events = new ArchDoorEvents();
        var chunk = new ChunkPos(-1, 2);
        var section = new ChunkSection(new PalettedContainer<>(Block.STATE_IDS, Blocks.AIR.getDefaultState(),
                PalettedContainer.PaletteProvider.BLOCK_STATE), null);
        section.setBlockState(1, 2, 3, Blocks.STONE.getDefaultState());
        events.scan(section, chunk, -32);
        assertTrue(events.takeSeeds().isEmpty());
        var door = Oikos.PANEL_DOORS.get(0).getDefaultState();
        section.setBlockState(0, 0, 15, door);
        section.setBlockState(15, 15, 0, door.with(PanelDoorBlock.FITTED, PanelDoorBlock.Fit.STANDARD));
        events.scan(section, chunk, -32);
        assertEquals(Set.of(new BlockPos(-16, -32, 47), new BlockPos(-1, -17, 32)), events.takeSeeds().keySet());
    }
}
