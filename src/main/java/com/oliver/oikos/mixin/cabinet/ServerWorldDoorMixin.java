package com.oliver.oikos.mixin.cabinet;

import com.oliver.oikos.ArchDoorEvents;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerWorld.class)
abstract class ServerWorldDoorMixin {
    // Includes forced joinery reflows that suppress ordinary neighbour notifications.
    @Inject(method = "onBlockChanged", at = @At("HEAD"))
    private void oikos$archChanged(BlockPos pos, BlockState before, BlockState after, CallbackInfo ci) {
        ArchDoorEvents.changed((ServerWorld) (Object) this, pos, before, after);
    }
}
