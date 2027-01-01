package com.oliver.oikos.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.oliver.oikos.HingeMotion;
import net.minecraft.client.render.ChunkBuilderMode;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.util.math.ChunkSectionPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Vanilla's default NONE otherwise ignores the immediate redraw flag. */
@Mixin(WorldRenderer.class)
abstract class WorldRendererDoorMixin {
    // Only the second mode check, for sections already scheduled to rebuild.
    // Replacement terrain renderers such as Sodium can omit this vanilla path.
    @ModifyExpressionValue(method = "updateChunks", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/option/SimpleOption;getValue()Ljava/lang/Object;", ordinal = 1))
    private Object oikos$prioritiseDoorSection(Object mode, @Local ChunkSectionPos section) {
        return mode == ChunkBuilderMode.NONE && HingeMotion.needsRedraw(section)
                ? ChunkBuilderMode.PLAYER_AFFECTED : mode;
    }
}
