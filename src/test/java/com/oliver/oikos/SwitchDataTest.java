package com.oliver.oikos;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SwitchDataTest {
    private static final Identifier DIMENSION = Identifier.of("minecraft", "overworld");
    private static final BlockPos LIGHT = new BlockPos(-39, -53, -177);

    @Test
    void storesImmutableAddressesOnlyOnceAndRoundTripsNegativeHeights() {
        var cursor = LIGHT.mutableCopy();
        var data = new SwitchData("  Salle à manger  ", List.of(cursor, LIGHT, LIGHT.east()), DIMENSION);
        cursor.set(BlockPos.ORIGIN);
        assertEquals("Salle à manger", data.name());
        assertEquals(List.of(LIGHT, LIGHT.east()), data.lights());
        assertThrows(UnsupportedOperationException.class, data.lights()::clear);
        assertEquals(data, SwitchData.fromNbt(data.toNbt()));
    }

    @Test
    void invalidOrOversizeTagsNeverBecomeLiveLinks() {
        assertNull(SwitchData.fromNbt(null));
        assertNull(SwitchData.fromNbt(new NbtCompound()));
        var tag = new SwitchData("窓際", List.of(LIGHT), DIMENSION).toNbt();
        for (String bad : List.of("", "  ", "\nX", "A§k", "x".repeat(SwitchData.MAX_NAME + 1))) {
            var invalid = tag.copy();
            invalid.putString("Name", bad);
            assertNull(SwitchData.fromNbt(invalid));
        }
        for (String dimension : List.of("", "?", "minecraft:")) {
            var invalid = tag.copy();
            invalid.putString("Dimension", dimension);
            assertNull(SwitchData.fromNbt(invalid));
        }
        tag.putLongArray("Lights", new long[0]);
        assertNull(SwitchData.fromNbt(tag));
        tag.putLongArray("Lights", new long[SwitchData.MAX_LIGHTS + 1]);
        assertNull(SwitchData.fromNbt(tag));
    }

    @Test
    void allLinkedAddressesMustFitTheMountingRadius() {
        assertTrue(SwitchNetwork.near(LIGHT, List.of(LIGHT.west(48), LIGHT.up(48))));
        assertFalse(SwitchNetwork.near(LIGHT, List.of(LIGHT.east(2), LIGHT.down(49))));
        assertFalse(SwitchNetwork.near(LIGHT, List.of(LIGHT.add(36, 0, -36))));
    }
}
