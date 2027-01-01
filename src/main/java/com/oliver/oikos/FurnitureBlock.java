package com.oliver.oikos;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.HorizontalFacingBlock;

/** Each design and finish has its own registered singleton. Its state codec
 * still serializes the published block ID and the complete property map. */
abstract class FurnitureBlock extends HorizontalFacingBlock {
    protected FurnitureBlock(Settings settings) {
        super(settings);
    }

    @Override
    protected final MapCodec<? extends FurnitureBlock> getCodec() {
        return MapCodec.unit(this);
    }
}
