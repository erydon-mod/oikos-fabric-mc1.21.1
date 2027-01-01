package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.network.packet.s2c.play.BlockEntityUpdateS2CPacket;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

/** One wall plate owns up to four independent circuits. Only their names go to render clients. */
public final class SwitchBlockEntity extends BlockEntity {
    private final SwitchData[] circuits = new SwitchData[SwitchLayout.MAX];
    private final String[] labels = new String[SwitchLayout.MAX];

    public SwitchBlockEntity(BlockPos pos, BlockState state) {
        super(Oikos.SWITCH_ENTITY, pos, state);
    }

    @Nullable public SwitchData data() { return data(0); }
    @Nullable public SwitchData data(int key) { return circuits[key]; }
    @Nullable public String label(int key) { return labels[key]; }

    public void setData(@Nullable SwitchData data) { setData(0, data); }

    public void setData(int key, @Nullable SwitchData data) {
        circuits[key] = data;
        labels[key] = data == null ? null : data.name();
        markDirty();
        if (world != null && !world.isClient) {
            var state = getCachedState();
            world.updateListeners(pos, state, state, Block.NOTIFY_LISTENERS);
        }
    }

    // Keep the original single-switch format in the first position.
    private static String circuit(int i) { return i == 0 ? "Circuit" : "Circuit" + (i + 1); }

    @Override protected void writeNbt(NbtCompound tag, RegistryWrapper.WrapperLookup registries) {
        super.writeNbt(tag, registries);
        for (int i = 0; i < circuits.length; i++) {
            if (circuits[i] != null) tag.put(circuit(i), circuits[i].toNbt());
        }
    }

    @Override public NbtCompound toInitialChunkDataNbt(RegistryWrapper.WrapperLookup registries) {
        var tag = new NbtCompound();
        for (int i = 0; i < labels.length; i++) {
            if (labels[i] != null) tag.putString("Label" + i, labels[i]);
        }
        return tag;
    }

    @Override public BlockEntityUpdateS2CPacket toUpdatePacket() {
        return BlockEntityUpdateS2CPacket.create(this);
    }

    @Override public void readNbt(NbtCompound tag, RegistryWrapper.WrapperLookup registries) {
        super.readNbt(tag, registries);
        for (int i = 0; i < circuits.length; i++) {
            circuits[i] = SwitchData.fromNbt(tag.getCompound(circuit(i)));
            String name = circuits[i] != null ? circuits[i].name() : tag.getString("Label" + i);
            labels[i] = SwitchData.validName(name) ? name : null;
        }
    }
}
