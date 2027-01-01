package com.oliver.oikos;

import net.minecraft.block.BlockState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LegacyPanellingTest {
    @BeforeAll static void register() { BookshelfBlockTest.registerFurniture(); }

    @Test void oldPaletteEntriesLoadAsEditableSingleWalls() {
        int checked = 0;
        for (String wood : List.of("walnut", "oak", "ebony")) {
            for (String style : List.of("modern", "gothic", "georgian")) {
                String id = "oikos:" + wood + "_" + style + "_panelling";
                for (var growth : Direction.Type.HORIZONTAL) for (int layers = 1; layers <= 8; layers++) {
                    for (String part : List.of("single", "bottom", "top", "dado", "extra", "middle", "crown")) {
                        for (boolean inlay : style.equals("modern") ? List.of(false) : List.of(false, true)) {
                            checkLegacyEntry(id, growth, layers, part, !style.equals("modern"), inlay);
                            checked++;
                        }
                    }
                }
            }
        }
        assertEquals(3360, checked);
    }

    private static void checkLegacyEntry(String id, Direction growth, int layers, String part,
                                         boolean hasInlay, boolean inlay) {
        // Construct the original palette directly. A round-trip from a new state
        // would include fields that were absent when the single walls were saved.
        var saved = new NbtCompound();
        saved.putString("Name", id);
        var properties = new NbtCompound();
        properties.putString("facing", growth.asString());
        properties.putString("layers", Integer.toString(layers));
        properties.putString("part", part);
        if (hasInlay) properties.putString("inlay", Boolean.toString(inlay));
        saved.put("Properties", properties);

        var state = BlockState.CODEC.parse(NbtOps.INSTANCE, saved).result().orElseThrow();
        assertSame(state, NbtHelper.toBlockState(Registries.BLOCK.getReadOnlyWrapper(), saved));
        assertEquals(id, Registries.BLOCK.getId(state.getBlock()).toString());
        assertEquals(growth, state.get(PanellingBlock.FACING));
        assertEquals(part, PanellingBlock.storedPart(state).asString());
        assertEquals(layers, state.get(PanellingBlock.LAYERS).intValue());
        assertEquals(hasInlay, state.contains(PanellingBlock.INLAY));
        assertEquals(inlay, PanellingBlock.inlay(state));
        assertFalse(state.get(Properties.WATERLOGGED));
        int original = PanellingBlock.bit(growth.getOpposite());
        assertEquals(original, PanellingBlock.faceMask(state));

        for (var side : Direction.values()) {
            if (side == growth.getOpposite()) continue;
            int mask = original | PanellingBlock.bit(side);
            var extended = PanellingBlock.withFaces(state, mask);
            assertSame(state.getBlock(), extended.getBlock());
            assertEquals(mask, PanellingBlock.faceMask(extended));
            assertEquals(layers, extended.get(PanellingBlock.LAYERS).intValue());
            assertEquals(inlay, PanellingBlock.inlay(extended));
            assertFalse(extended.get(Properties.WATERLOGGED));
        }
    }
}
