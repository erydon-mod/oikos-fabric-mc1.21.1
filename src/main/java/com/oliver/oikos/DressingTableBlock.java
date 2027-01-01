package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.piston.PistonBehavior;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.state.StateManager;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;

/** A one-cell console. Only the outside ends of a longer run carry deep drawer banks. */
public final class DressingTableBlock extends FurnitureBlock implements BedroomFurniture {
    public static final int HEIGHT = 64;
    private final String wood, style;
    private final VoxelShape[][] shapes = new VoxelShape[Run.values().length][4];

    public DressingTableBlock(Settings settings, String wood, String style) {
        super(settings.nonOpaque().dynamicBounds().pistonBehavior(PistonBehavior.DESTROY));
        this.wood = wood;
        this.style = style;
        for (var front : Direction.Type.HORIZONTAL) for (var run : Run.values()) {
            boolean modern = style.equals("modern");
            boolean gothic = style.equals("gothic");
            boolean single = run == Run.SINGLE;
            int end = single ? 32 : modern ? 24 : 26;
            int depth = modern ? 24 : 26;
            var shape = new BedroomShape(front, 0, 0, 0);
            shape.box(run.min(end), modern ? 56 : 59.625, -depth, run.max(end), HEIGHT, depth);
            if (!modern && (!gothic || single)) shape.box(-32, 56.5, -23, 32, 60, 24);
            for (int sign : new int[]{-1, 1}) {
                if (run == Run.MIDDLE || run == Run.LEFT && sign > 0 || run == Run.RIGHT && sign < 0) continue;
                double x = sign * (single ? 29.5 : modern ? 19 : 18);
                int radius = single || modern ? 2 : 3;
                for (int z : new int[]{-19, 19}) {
                    shape.box(x - radius, 0, z - radius, x + radius, single || modern ? 57 : 45, z + radius);
                }
                if (gothic) shape.box(x - 1.5, 6, -19, x + 1.5, 9, 19);
                if (!single && !modern) shape.box(sign * 11.5 - 11.5, 44, -23, sign * 11.5 + 11.5, 60, 23);
            }
            shapes[run.ordinal()][front.getHorizontal()] = shape.build();
        }
    }

    public String wood() { return wood; }
    public String style() { return style; }
    public String path() { return wood + "_" + style + "_dressing_table"; }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext context) {
        return BedroomFurniture.placeTable(getDefaultState(), context);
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
        return shapes[BedroomFurniture.run(world, pos, state).ordinal()][state.get(FACING).getHorizontal()];
    }
}
