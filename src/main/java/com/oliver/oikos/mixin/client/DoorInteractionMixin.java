package com.oliver.oikos.mixin.client;

import com.llamalad7.mixinextras.sugar.Local;
import com.oliver.oikos.client.DoorTargeting;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.util.hit.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ClientPlayerInteractionManager.class)
abstract class DoorInteractionMixin {
    @ModifyVariable(method = "interactBlock", at = @At("HEAD"), argsOnly = true)
    private BlockHitResult oikos$useLeaf(BlockHitResult hit, @Local(argsOnly = true) ClientPlayerEntity player) {
        return DoorTargeting.interactionHit(player.getWorld(), hit);
    }
}
