package com.oliver.oikos;

import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.StairShape;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.WorldAccess;

/** Two fixed stair sections complete a one-block rise over a two-block run. */
public final class ShallowStairsBlock extends WoodStairsBlock {
    private static final VoxelShape[][][] SHAPES = new VoxelShape[2][4][StairShape.values().length];
    private final boolean upper;

    static {
        for (var front : Direction.Type.HORIZONTAL) {
            for (var shape : StairShape.values()) {
                var lower = profile(front, shape);
                SHAPES[0][front.getHorizontal()][shape.ordinal()] = lower;
                SHAPES[1][front.getHorizontal()][shape.ordinal()] = lower.offset(0, .5, 0);
            }
        }
    }

    ShallowStairsBlock(BlockState base, Settings settings, boolean upper) {
        super(base, settings);
        this.upper = upper;
        setDefaultState(getDefaultState().with(HALF, upper ? BlockHalf.TOP : BlockHalf.BOTTOM));
    }

    public boolean upper() {
        return upper;
    }

    // Build each horizontal contour once. Rounded to a sixteenth, the underside
    // rises by one unit every two units of run. At corners the uphill planes
    // meet on the diagonal, so their lower contours intersect for inside turns.
    private static VoxelShape profile(Direction front, StairShape shape) {
        boolean inside = shape == StairShape.INNER_LEFT || shape == StairShape.INNER_RIGHT;
        boolean left = shape == StairShape.INNER_LEFT || shape == StairShape.OUTER_LEFT;
        Direction turn = left ? front.rotateYCounterclockwise() : front.rotateYClockwise();
        VoxelShape result = createCuboidShape(0, 0, 0, 16, 4, 16);
        for (int i = 0; i <= 8; i++) {
            boolean high = i == 8;
            int y = high ? 4 : i - 8;
            int length = high ? 8 : 2 * i + 1;
            var band = strip(front, high, y, length);
            if (shape != StairShape.STRAIGHT) {
                var wing = strip(turn, high, y, length);
                band = VoxelShapes.combine(band, wing, inside == high ? BooleanBiFunction.OR : BooleanBiFunction.AND);
            }
            result = VoxelShapes.combine(result, band, BooleanBiFunction.OR);
        }
        return result;
    }

    private static VoxelShape strip(Direction facing, boolean high, int y, int length) {
        var side = high ? facing : facing.getOpposite();
        int x = side == Direction.EAST ? 16 - length : 0;
        int z = side == Direction.SOUTH ? 16 - length : 0;
        return createCuboidShape(x, y, z, side == Direction.WEST ? length : 16, y + (high ? 4 : 1),
                side == Direction.NORTH ? length : 16);
    }

    @Override
    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return SHAPES[upper ? 1 : 0][state.get(FACING).getHorizontal()][state.get(SHAPE).ordinal()];
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext context) {
        var world = context.getWorld();
        var pos = context.getBlockPos();
        var state = getDefaultState().with(FACING, context.getHorizontalPlayerFacing())
                .with(WATERLOGGED, world.getFluidState(pos).getFluid() == Fluids.WATER);
        return state.with(SHAPE, corner(state, world, pos));
    }

    @Override
    public BlockState getStateForNeighborUpdate(BlockState state, Direction side, BlockState neighbour,
                                                WorldAccess world, BlockPos pos, BlockPos neighbourPos) {
        if (state.get(WATERLOGGED)) world.scheduleFluidTick(pos, Fluids.WATER, Fluids.WATER.getTickRate(world));
        return side.getAxis().isHorizontal() ? state.with(SHAPE, corner(state, world, pos)) : state;
    }

    // Builder tools may flip HALF independently of the section selected by the item.
    private boolean matches(BlockState other) {
        if (other.getBlock() instanceof ShallowStairsBlock section) return upper == section.upper;
        return isStairs(other) && other.get(HALF) == getDefaultState().get(HALF);
    }

    StairShape corner(BlockState state, BlockView world, BlockPos pos) {
        var front = state.get(FACING);
        for (int offset = 1; offset >= -1; offset -= 2) {
            var neighbour = world.getBlockState(pos.offset(front, offset));
            if (!matches(neighbour)) continue;
            var turn = neighbour.get(FACING);
            if (turn.getAxis() == front.getAxis()) continue;
            var across = world.getBlockState(pos.offset(turn, -offset));
            if (matches(across) && across.get(FACING) == front) continue;
            boolean left = turn == front.rotateYCounterclockwise();
            if (offset > 0) return left ? StairShape.OUTER_LEFT : StairShape.OUTER_RIGHT;
            return left ? StairShape.INNER_LEFT : StairShape.INNER_RIGHT;
        }
        return StairShape.STRAIGHT;
    }
}
