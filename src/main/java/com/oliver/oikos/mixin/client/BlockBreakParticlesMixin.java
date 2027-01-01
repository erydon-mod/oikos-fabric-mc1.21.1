package com.oliver.oikos.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.oliver.oikos.client.BreakParticles;
import net.minecraft.block.BlockState;
import net.minecraft.client.particle.BlockDustParticle;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleManager;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ParticleManager.class)
abstract class BlockBreakParticlesMixin {
    @Shadow protected ClientWorld world;
    @Shadow public abstract void addParticle(Particle particle);

    // Keep vanilla's break-effect checks, sprite and tint. Mining hits use a separate method.
    @WrapOperation(method = "addBlockBreakParticles", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/shape/VoxelShape;forEachBox(Lnet/minecraft/util/shape/VoxelShapes$BoxConsumer;)V"))
    private void oikos$breakFurniture(VoxelShape outline, VoxelShapes.BoxConsumer boxes,
                                      Operation<Void> original, BlockPos pos, BlockState state) {
        if (!BreakParticles.handles(state)) {
            original.call(outline, boxes);
            return;
        }
        BreakParticles.emit(state, outline, (x, y, z, vx, vy, vz) ->
                addParticle(new BlockDustParticle(world, pos.getX() + x, pos.getY() + y, pos.getZ() + z,
                        vx, vy, vz, state, pos)));
    }
}
