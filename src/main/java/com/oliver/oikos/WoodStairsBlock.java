package com.oliver.oikos;

import net.minecraft.block.BlockState;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.enums.StairShape;
import net.minecraft.util.BlockMirror;

/** Both reflections reverse the handedness of a stair corner, even when its facing stays fixed. */
public class WoodStairsBlock extends StairsBlock {
    WoodStairsBlock(BlockState base, Settings settings) {
        super(base, settings);
    }

    @Override
    public BlockState mirror(BlockState state, BlockMirror mirror) {
        if (mirror == BlockMirror.NONE) return state;
        var shape = switch (state.get(SHAPE)) {
            case INNER_LEFT -> StairShape.INNER_RIGHT;
            case INNER_RIGHT -> StairShape.INNER_LEFT;
            case OUTER_LEFT -> StairShape.OUTER_RIGHT;
            case OUTER_RIGHT -> StairShape.OUTER_LEFT;
            case STRAIGHT -> StairShape.STRAIGHT;
        };
        return state.with(FACING, mirror.apply(state.get(FACING))).with(SHAPE, shape);
    }
}
