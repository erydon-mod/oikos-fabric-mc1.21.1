package com.oliver.oikos;

import com.google.gson.Gson;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.WorldAccess;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;

/** One quarter turn per pivot. Only the highest pivot carries the landing. */
public final class SpiralStairBlock extends FurnitureBlock {
    public static final BooleanProperty CAP = BooleanProperty.of("cap");
    private final String wood;

    public SpiralStairBlock(Settings settings, String wood) {
        super(settings.nonOpaque());
        this.wood = wood;
        setDefaultState(getDefaultState().with(FACING, Direction.NORTH).with(CAP, true));
    }

    public String wood() { return wood; }
    public String path() { return wood + "_polished_stairs_spiral_large"; }

    @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, CAP);
    }

    @Override public BlockState getPlacementState(ItemPlacementContext context) {
        var world = context.getWorld();
        var pos = context.getBlockPos();
        return placement(world.getBlockState(pos.down()), world.getBlockState(pos.up()), context.getHorizontalPlayerFacing());
    }

    BlockState placement(BlockState below, BlockState above, Direction facing) {
        if (below.getBlock() instanceof SpiralStairBlock) facing = below.get(FACING).rotateYClockwise();
        else if (above.getBlock() instanceof SpiralStairBlock) facing = above.get(FACING).rotateYCounterclockwise();
        return getDefaultState().with(FACING, facing).with(CAP, !(above.getBlock() instanceof SpiralStairBlock));
    }

    // Axiom can paste a whole column without running placement or updates.
    static BlockState select(BlockState state, BlockState foot, int height, boolean cap) {
        return state.with(FACING, Direction.fromHorizontal(foot.get(FACING).getHorizontal() + height)).with(CAP, cap);
    }

    @Override public BlockState getStateForNeighborUpdate(BlockState state, Direction side, BlockState neighbour,
                                                          WorldAccess world, BlockPos pos, BlockPos neighbourPos) {
        return side == Direction.UP ? state.with(CAP, !(neighbour.getBlock() instanceof SpiralStairBlock)) : state;
    }

    @Override public BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override public BlockState mirror(BlockState state, BlockMirror mirror) {
        return state.with(FACING, mirror.apply(state.get(FACING)));
    }

    @Override public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return Shapes.COLLISION[index(state)];
    }

    @Override public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        return Shapes.COLLISION[index(state)];
    }

    @Override public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return Shapes.OUTLINE[index(state)];
    }

    @Override public VoxelShape getRaycastShape(BlockState state, BlockView world, BlockPos pos) {
        return Shapes.OUTLINE[index(state)];
    }

    private static int index(BlockState state) {
        return state.get(FACING).getHorizontal() + (state.get(CAP) ? 4 : 0);
    }

    // Retain the detailed tread sides for picking. The collision and wireframe
    // grids are fitted offline and shared by all timber finishes.
    private static final class Shapes {
        private static final VoxelShape[] COLLISION = new VoxelShape[8], OUTLINE = new VoxelShape[8];
        private record Parts(double[][] flight, double[][] capped) {}
        static {
            String path = "/assets/oikos/spiral/shapes.json.gz";
            try (var stream = Shapes.class.getResourceAsStream(path)) {
                if (stream == null) throw new IOException("Missing " + path);
                try (var reader = new InputStreamReader(new GZIPInputStream(stream), StandardCharsets.UTF_8)) {
                    var parts = new Gson().fromJson(reader, Parts.class);
                    for (var facing : Direction.Type.HORIZONTAL) {
                        int i = facing.getHorizontal();
                        // The unrotated ERYDON model is the west-facing state.
                        var front = facing.rotateYCounterclockwise();
                        COLLISION[i] = JoineryLayout.grid(InteractionBoxes.stair("flight"), front);
                        COLLISION[i+4] = JoineryLayout.grid(InteractionBoxes.stair("landing"), front);
                        OUTLINE[i] = JoineryLayout.grid(InteractionBoxes.stair("outline"), front,
                                JoineryLayout.grid(parts.flight, front));
                        OUTLINE[i+4] = JoineryLayout.grid(InteractionBoxes.stair("upper"), front,
                                JoineryLayout.grid(parts.capped, front));
                    }
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}
