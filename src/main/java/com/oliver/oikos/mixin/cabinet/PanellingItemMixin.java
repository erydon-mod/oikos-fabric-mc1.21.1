package com.oliver.oikos.mixin.cabinet;

import com.oliver.oikos.PanellingBlock;
import net.minecraft.block.BlockState;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockItem.class)
abstract class PanellingItemMixin {
    // Panelling already applied the copied layout on fresh placement. Vanilla
    // would apply it again after a click and undo face additions or thickening.
    @Inject(method = "placeFromNbt", at = @At("HEAD"), cancellable = true)
    private void oikos$keepPanelEdit(BlockPos pos, World world, ItemStack stack, BlockState state,
                                     CallbackInfoReturnable<BlockState> result) {
        if (state.getBlock() instanceof PanellingBlock) result.setReturnValue(state);
    }
}
