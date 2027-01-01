package com.oliver.oikos;

import net.minecraft.item.ItemStack;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Each switch owns its own addresses. No reverse index or persistent power bit. */
public record SwitchData(String name, List<BlockPos> lights, Identifier dimension) {
    public static final int MAX_LIGHTS = 64;
    public static final int MAX_NAME = 28;
    private static final String KEY = "OikosSwitch";

    public SwitchData {
        if (dimension == null || dimension.getPath().isEmpty() || !validName(name) || lights.isEmpty() || lights.size() > MAX_LIGHTS) {
            throw new IllegalArgumentException("Invalid light switch");
        }
        name = name.strip();
        lights = lights.stream().map(BlockPos::toImmutable).distinct().toList();
    }

    public static boolean validName(String name) {
        return name != null && !name.isBlank() && name.length() <= MAX_NAME
                && name.codePoints().noneMatch(c -> Character.isISOControl(c) || c == 0xa7);
    }

    public NbtCompound toNbt() {
        var result = new NbtCompound();
        result.putString("Name", name);
        result.putString("Dimension", dimension.toString());
        result.putLongArray("Lights", lights.stream().mapToLong(BlockPos::asLong).toArray());
        return result;
    }

    @Nullable
    public static SwitchData fromNbt(@Nullable NbtCompound nbt) {
        if (nbt == null || !nbt.contains("Lights", NbtElement.LONG_ARRAY_TYPE)) return null;
        var values = nbt.getLongArray("Lights");
        if (values.length == 0 || values.length > MAX_LIGHTS) return null;
        String name = nbt.getString("Name");
        var key = Identifier.tryParse(nbt.getString("Dimension"));
        if (!validName(name) || key == null || key.getPath().isEmpty()) return null;
        var lights = new ArrayList<BlockPos>(values.length);
        for (long value : values) lights.add(BlockPos.fromLong(value));
        return new SwitchData(name, lights, key);
    }

    public void write(ItemStack stack) {
        NbtComponent.set(DataComponentTypes.CUSTOM_DATA, stack, tag -> tag.put(KEY, toNbt()));
        stack.set(DataComponentTypes.CUSTOM_NAME, Text.literal(name));
    }

    @Nullable
    public static SwitchData read(ItemStack stack) {
        var data = stack.get(DataComponentTypes.CUSTOM_DATA);
        return data == null ? null : fromNbt(data.copyNbt().getCompound(KEY));
    }
}
