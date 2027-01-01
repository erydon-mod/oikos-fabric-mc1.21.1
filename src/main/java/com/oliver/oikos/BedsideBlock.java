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

/** The lamp rests on the top at five eighths. Drawers and cupboards are decorative. */
public final class BedsideBlock extends FurnitureBlock implements BedroomFurniture {
    public static final int HEIGHT = 40;
    private final String wood, style;
    private final VoxelShape[][] shapes = new VoxelShape[Run.values().length][4];

    public BedsideBlock(Settings settings, String wood, String style) {
        super(settings.nonOpaque().dynamicBounds());
        this.wood = wood;
        this.style = style;
        for (var front : Direction.Type.HORIZONTAL) for (var run : Run.values()) {
            var shape = new BedroomShape(front, 0, 0, 0);
            if (style.equals("georgian")) {
                shape.box(run.min(22), 37, -18.5, run.max(22), HEIGHT, 18.5);
                shape.box(run.min(20), 6, -17, run.max(20), 37, 17.5);
            } else {
                boolean gothic = style.equals("gothic");
                shape.box(run.min(21), 38, -18, run.max(21), HEIGHT, 18);
                shape.box(run.min(20), gothic ? 13 : 25, -17, run.max(20), 38, 17);
                shape.box(run.min(18), gothic ? 4 : 6, -16, run.max(18), gothic ? 6 : 8, 16);
            }
            for (int x : new int[]{run.min(20) + 3, run.max(20) - 3}) for (int z : new int[]{-14, 14}) {
                shape.box(x - 2, 0, z - 2, x + 2, 25, z + 2);
            }
            shapes[run.ordinal()][front.getHorizontal()] = shape.build();
        }
    }

    public String wood() { return wood; }
    public String style() { return style; }
    public String path() { return wood + "_" + style + "_bedside_table"; }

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
