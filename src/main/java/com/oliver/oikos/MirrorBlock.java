package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.state.StateManager;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;

/** One thin plate. Frame joins are determined at chunk build time. */
public final class MirrorBlock extends FurnitureBlock implements BedroomFurniture {
    private static final VoxelShape[][] SHAPES = new VoxelShape[4][8];

    static {
        for (Direction front : Direction.Type.HORIZONTAL) {
            for (int inset = 0; inset < 8; inset++) {
                double x = front.getOffsetX(), z = front.getOffsetZ();
                double depth = 4 / 64.0;
                double centre = (depth - 1) / 2 - inset / 8.0;
                double cx = .5 + x * centre, cz = .5 + z * centre;
                double rx = x == 0 ? .5 : depth / 2, rz = z == 0 ? .5 : depth / 2;
                SHAPES[front.getHorizontal()][inset] = VoxelShapes.cuboid(cx-rx, 0, cz-rz, cx+rx, 1, cz+rz);
            }
        }
    }

    private final String wood, style;

    MirrorBlock(Settings settings, String wood, String style) {
        super(settings.nonOpaque().noCollision().dynamicBounds());
        this.wood = wood;
        this.style = style;
    }

    public String wood() { return wood; }
    public String style() { return style; }
    public String path() { return wood + "_" + style + "_mirror"; }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext context) {
        var front = context.getSide();
        var against = context.getBlockPos().offset(front.getOpposite());
        var neighbor = context.getWorld().getBlockState(against);
        if (neighbor.getBlock() instanceof MirrorBlock) front = neighbor.get(FACING);
        if (!front.getAxis().isHorizontal()) front = context.getHorizontalPlayerFacing().getOpposite();
        return getDefaultState().with(FACING, front);
    }

    @Override
    public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        return VoxelShapes.empty();
    }

    @Override
    public boolean isTransparent(BlockState state, BlockView world, BlockPos pos) {
        return state.getFluidState().isEmpty();
    }

    @Override
    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        var front = state.get(FACING);
        int inset = world == null ? 0 : PanellingBlock.insetEighths(world, pos, front);
        return SHAPES[front.getHorizontal()][inset];
    }
}
