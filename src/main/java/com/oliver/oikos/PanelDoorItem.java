package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemPlacementContext;
import org.jetbrains.annotations.Nullable;

/** ERYDON intentionally makes the empty middle sections of an arch replaceable.
 * A panel door clicked against that face belongs in the adjacent row instead. */
final class PanelDoorItem extends BlockItem {
    PanelDoorItem(Block block, Settings settings) {
        super(block, settings);
    }

    @Override @Nullable public ItemPlacementContext getPlacementContext(ItemPlacementContext context) {
        var world = context.getWorld();
        var hit = context.getBlockPos();
        if (!world.isInBuildLimit(hit) || !world.isChunkLoaded(hit)) return null;
        var support = world.getBlockState(hit);
        if (!ArchDoorFit.isArch(support)) return context;
        var side = context.getSide();
        if (!context.canReplaceExisting() || !ArchDoorFit.aligned(support, side)) return null;
        var outside = hit.offset(side);
        var player = context.getPlayer();
        if (!world.isInBuildLimit(outside) || !world.isChunkLoaded(outside)
                || !world.getWorldBorder().contains(outside)
                || player != null && !world.canPlayerModifyAt(player, outside)
                || ArchDoorFit.isArch(world.getBlockState(outside))) return null;
        var placement = ItemPlacementContext.offset(context, outside, side);
        return placement.canReplaceExisting() ? placement : null;
    }
}
