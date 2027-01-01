package com.oliver.oikos.mixin.cabinet;

import com.oliver.oikos.SinkMigration;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(NbtHelper.class)
abstract class SinkStructureMixin {
    @ModifyVariable(method = "toBlockState", at = @At("HEAD"), argsOnly = true)
    private static NbtCompound oikos$readOldSinks(NbtCompound tag) {
        return SinkMigration.upgrade(tag);
    }
}
