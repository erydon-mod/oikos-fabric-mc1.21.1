package com.oliver.oikos;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.oliver.oikos.BathroomBlock.*;
import static org.junit.jupiter.api.Assertions.*;

class SinkMigrationTest {
    @BeforeAll static void register() { BookshelfBlockTest.registerFurniture(); }

    @Test void oldPaletteAndStructureStatesRoundTripWithoutExtraRegistryEntries() {
        assertEquals(15, Oikos.BATHROOMS.size());
        for (var sink : Oikos.BATHROOMS) {
            if (sink.fixture() != Fixture.SINK) continue;
            var id = Registries.BLOCK.getId(sink);
            var old = Identifier.of("oikos", sink.path().replace("_sink", "_large_sink"));
            assertSame(sink, Registries.BLOCK.get(old));
            assertSame(sink.asItem(), Registries.ITEM.get(old));
            assertFalse(Registries.BLOCK.getIds().contains(old));
            assertFalse(Registries.ITEM.getIds().contains(old));
            for (var facing : Direction.Type.HORIZONTAL) for (int mask = 0; mask < 12; mask++) {
                boolean large = mask >= 4;
                BlockState owner = sink.getDefaultState().with(FACING, facing)
                        .with(ON, (mask & 1) != 0).with(PEDESTAL, (mask & 2) != 0)
                        .with(LARGE, large).with(OFFSET, large ? Offset.RIGHT : Offset.CENTRE);
                for (boolean legacyId : new boolean[]{false, true}) {
                    var tag = NbtHelper.fromBlockState(owner);
                    var props = tag.getCompound("Properties");
                    props.remove("offset");
                    props.putString("secondary", Boolean.toString(mask >= 8));
                    if (legacyId) {
                        props.remove("large");
                        if (large) tag.putString("Name", old.toString());
                        else props.remove("secondary");
                    }
                    var expected = mask >= 8 ? Blocks.AIR.getDefaultState() : owner;
                    var original = tag.copy();
                    assertSame(expected, NbtHelper.toBlockState(Registries.BLOCK.getReadOnlyWrapper(), tag));
                    var decoded = BlockState.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
                    assertSame(expected, decoded);
                    assertEquals(original, tag);
                    var saved = (NbtCompound) BlockState.CODEC.encodeStart(NbtOps.INSTANCE, decoded)
                            .getOrThrow();
                    assertEquals(mask >= 8 ? "minecraft:air" : id.toString(), saved.getString("Name"));
                    assertSame(saved, SinkMigration.upgrade(saved));
                }
                for (var offset : Offset.values()) {
                    var current = owner.with(OFFSET, offset);
                    var saved = NbtHelper.fromBlockState(current);
                    assertSame(current, NbtHelper.toBlockState(Registries.BLOCK.getReadOnlyWrapper(), saved));
                }
            }
        }
    }
}
