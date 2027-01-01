package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.state.StateManager;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;

/** Solid furniture with two recessed openings. Only the four closed faces occlude neighbours. */
public class BookshelfBlock extends FurnitureBlock {
    private static final VoxelShape BOARDS = VoxelShapes.union(
            Block.createCuboidShape(0, 0, 0, 16, 0.75, 16),
            Block.createCuboidShape(0, 7.75, 0, 16, 8.25, 16),
            Block.createCuboidShape(0, 15.25, 0, 16, 16, 16));
    private static final VoxelShape NORTH_SOUTH = VoxelShapes.union(BOARDS,
            Block.createCuboidShape(0, 0, 0, 0.75, 16, 16),
            Block.createCuboidShape(15.25, 0, 0, 16, 16, 16),
            Block.createCuboidShape(0, 0, 7.5, 16, 16, 8.5));
    private static final VoxelShape EAST_WEST = VoxelShapes.union(BOARDS,
            Block.createCuboidShape(0, 0, 0, 16, 16, 0.75),
            Block.createCuboidShape(0, 0, 15.25, 16, 16, 16),
            Block.createCuboidShape(7.5, 0, 0, 8.5, 16, 16));

    public BookshelfBlock(Settings settings) {
        super(settings);
        setDefaultState(getDefaultState().with(FACING, Direction.NORTH));
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext context) {
        return placedFacing(context.getHorizontalPlayerFacing());
    }

    BlockState placedFacing(Direction playerFacing) {
        return getDefaultState().with(FACING, playerFacing.getOpposite());
    }

    @Override
    public BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, BlockMirror mirror) {
        return rotate(state, mirror.getRotation(state.get(FACING)));
    }

    @Override
    public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        return state.get(FACING).getAxis() == Direction.Axis.Z ? NORTH_SOUTH : EAST_WEST;
    }
}
