package com.oliver.oikos;

import net.minecraft.block.BlockState;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;

import static net.minecraft.block.HorizontalFacingBlock.FACING;

/** Registry and material keys shared by both woods and their item models. */
public interface BedroomFurniture {
    String wood();
    String style();
    String path();

    /** The same two local checks drive the mesh and the collision shape.
     * Joins work across chunk borders and on pastes which skip neighbour updates. */
    enum Run {
        SINGLE("single"), LEFT("left"), MIDDLE("middle"), RIGHT("right");

        public final String mesh;

        Run(String mesh) { this.mesh = mesh; }

        int min(int width) { return this == RIGHT || this == MIDDLE ? -32 : -width; }
        int max(int width) { return this == LEFT || this == MIDDLE ? 32 : width; }
    }

    static Run run(BlockView world, BlockPos pos, BlockState state) {
        if (world == null || pos == null || state == null) return Run.SINGLE;
        var facing = state.get(FACING);
        var front = state.getBlock() instanceof FourPosterBedBlock ? facing.getOpposite() : facing;
        var left = front.rotateYClockwise();
        boolean before = matches(state, world.getBlockState(pos.offset(left)));
        boolean after = matches(state, world.getBlockState(pos.offset(left.getOpposite())));
        if (before) return after ? Run.MIDDLE : Run.RIGHT;
        return after ? Run.LEFT : Run.SINGLE;
    }

    static boolean matches(BlockState state, BlockState other) {
        return other.isOf(state.getBlock()) && state.get(FACING) == other.get(FACING)
                && (!(state.getBlock() instanceof FourPosterBedBlock)
                || state.get(FourPosterBedBlock.PART) == other.get(FourPosterBedBlock.PART)
                && state.get(FourPosterBedBlock.SECTION).equals(other.get(FourPosterBedBlock.SECTION)));
    }

    static BlockState placeTable(BlockState state, ItemPlacementContext context) {
        Direction side = context.getSide();
        if (!context.canReplaceExisting() && side.getAxis().isHorizontal()) {
            var clicked = context.getWorld().getBlockState(context.getBlockPos().offset(side.getOpposite()));
            if (clicked.isOf(state.getBlock()) && clicked.get(FACING).getAxis() != side.getAxis()) return clicked;
        }
        return state.with(FACING, context.getHorizontalPlayerFacing().getOpposite());
    }
}
