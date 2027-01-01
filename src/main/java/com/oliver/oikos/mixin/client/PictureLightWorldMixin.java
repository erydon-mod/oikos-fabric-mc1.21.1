package com.oliver.oikos.mixin.client;

import com.oliver.oikos.client.PictureLighting;
import net.minecraft.block.BlockState;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientWorld.class)
abstract class PictureLightWorldMixin {
    @Inject(method = "scheduleBlockRerenderIfNeeded", at = @At("HEAD"))
    private void oikos$pictureLightChanged(BlockPos pos, BlockState before, BlockState after, CallbackInfo ci) {
        PictureLighting.changed((ClientWorld) (Object) this, pos, before, after);
    }
}
