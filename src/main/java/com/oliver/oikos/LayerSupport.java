package com.oliver.oikos;

import net.minecraft.block.BlockState;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Properties;

/** Foreign blocks can declare independent property instances for the same saved values. */
final class LayerSupport {
    private LayerSupport() {}

    /** Zero means the block does not expose the eight-step layer contract. */
    static int depth(BlockState state) {
        if (state.contains(Properties.LAYERS)) return state.get(Properties.LAYERS);
        var field = state.getBlock().getStateManager().getProperty("layers");
        if (!(field instanceof IntProperty layers)) return 0;
        var range = layers.getValues();
        return range.size() == 8 && range.contains(1) && range.contains(8) ? state.get(layers) : 0;
    }

    /** Null distinguishes a missing top flag from a bottom layer. */
    static Boolean top(BlockState state) {
        var field = state.getBlock().getStateManager().getProperty("top");
        return field instanceof BooleanProperty top ? state.get(top) : null;
    }
}
