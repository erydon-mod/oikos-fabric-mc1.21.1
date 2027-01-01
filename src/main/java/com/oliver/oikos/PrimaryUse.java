package com.oliver.oikos;

import com.oliver.oikos.options.Options;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.BucketItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;

/** Let matching pieces build, and reserve tools in either hand before Minecraft tries the main hand. */
final class PrimaryUse {
    private PrimaryUse() {}

    static boolean reserved(ItemStack hand) {
        return hand.isOf(Items.DEBUG_STICK) || hand.getItem() instanceof BucketItem;
    }

    static boolean available(BlockState state, boolean sneaking, ItemStack main, ItemStack off) {
        if (reserved(off) || !Options.primary(state, main)) return false;
        if (sneaking && (main.getItem() instanceof BlockItem || off.getItem() instanceof BlockItem)) return false;
        return !main.isEmpty() || off.isEmpty() || !off.isOf(state.getBlock().asItem());
    }

    static boolean available(BlockState state, PlayerEntity player, Hand hand) {
        return hand == Hand.MAIN_HAND && available(state, player.isSneaking(),
                player.getMainHandStack(), player.getOffHandStack());
    }
}
