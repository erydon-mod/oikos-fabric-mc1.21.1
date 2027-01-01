package com.oliver.oikos.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.oliver.oikos.client.DoorTargeting;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.entity.Entity;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GameRenderer.class)
abstract class DoorTargetMixin {
    // Supplement only the crosshair's block pick, before the normal entity comparison.
    @WrapOperation(method = "findCrosshairTarget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/Entity;raycast(DFZ)Lnet/minecraft/util/hit/HitResult;"))
    private HitResult oikos$pickLeaf(Entity camera, double reach, float tickDelta, boolean fluids,
                                     Operation<HitResult> original) {
        var hit = original.call(camera, reach, tickDelta, fluids);
        return hit instanceof BlockHitResult block
                ? DoorTargeting.pick(camera.getWorld(), camera.getCameraPosVec(tickDelta), block, camera, reach) : hit;
    }
}
