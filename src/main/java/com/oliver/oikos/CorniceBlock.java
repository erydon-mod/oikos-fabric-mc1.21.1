package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.state.StateManager;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The front points into the room. The two walls of a corner can have independent depths. */
public final class CorniceBlock extends FurnitureBlock {
    public enum Turn { STRAIGHT, INNER, OUTER }

    // Canonical corner: a north-facing course turns onto an east-facing one.
    // Insets are multiples of the eighth-block pitch of both panels and ornament.
    public record Layout(Direction front, Turn turn, int inset, int crossInset) {
        public Direction cross() { return front.rotateYClockwise(); }
        public VoxelShape shape() { return SHAPES.computeIfAbsent(this, Layout::build); }

        private VoxelShape build() {
            if (turn == Turn.OUTER) return box(0, 13, 3, 16);
            int x = -2 * crossInset, z = 16 + 2 * inset;
            var rail = box(x, z - 3, 16, z);
            return turn == Turn.STRAIGHT ? rail : VoxelShapes.union(rail, box(x, 0, x + 3, z));
        }

        private VoxelShape box(int x, int z, int X, int Z) {
            return switch (front) {
                case NORTH -> createCuboidShape(x, 12, z, X, 16, Z);
                case EAST -> createCuboidShape(16-Z, 12, x, 16-z, 16, X);
                case SOUTH -> createCuboidShape(16-X, 12, 16-Z, 16-x, 16, 16-z);
                case WEST -> createCuboidShape(z, 12, 16-X, Z, 16, 16-x);
                default -> throw new IllegalArgumentException("Vertical cornice");
            };
        }
    }

    private static final Map<Layout, VoxelShape> SHAPES = new ConcurrentHashMap<>();
    private final String wood, style;

    CorniceBlock(Settings settings, String wood, String style) {
        super(settings.nonOpaque().dynamicBounds());
        this.wood = wood;
        this.style = style;
        setDefaultState(getDefaultState().with(FACING, Direction.NORTH));
    }

    public String wood() { return wood; }
    public String style() { return style; }
    public String path() { return wood + "_" + style + "_cornice"; }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext context) {
        var side = context.getSide();
        var world = context.getWorld();
        var pos = context.getBlockPos();
        var clicked = world.getBlockState(pos.offset(side.getOpposite()));
        if (side.getAxis().isHorizontal()) {
            // Following an exposed end continues that rail, even on a corner.
            if (clicked.getBlock() instanceof CorniceBlock) {
                var along = clicked.get(FACING);
                if (along.getAxis() != side.getAxis()) return getDefaultState().with(FACING, along);
                var fit = layout(world, pos.offset(side.getOpposite()), clicked);
                if (fit.turn != Turn.STRAIGHT) {
                    return getDefaultState().with(FACING, fit.front == along ? fit.cross() : fit.front);
                }
            }
            return getDefaultState().with(FACING, side);
        }
        // Clicking the ceiling fits the nearest wall. At a corner aim near
        // the edge to choose which run to start, or use the player's facing in free space.
        var hit = context.getHitPos();
        Direction front = context.getHorizontalPlayerFacing().getOpposite();
        double best = Double.POSITIVE_INFINITY;
        for (var wall : Direction.Type.HORIZONTAL) {
            var at = pos.offset(wall);
            var support = world.getBlockState(at);
            if (PanellingBlock.panelFace(support, wall.getOpposite()) == null
                    && !support.isSideSolidFullSquare(world, at, wall.getOpposite())) continue;
            double distance = hit.squaredDistanceTo(at.getX()+.5, at.getY()+.5, at.getZ()+.5);
            if (distance < best) {
                best = distance;
                front = wall.getOpposite();
            }
        }
        return getDefaultState().with(FACING, front);
    }

    @Override
    public BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, BlockMirror mirror) {
        return state.with(FACING, mirror.apply(state.get(FACING)));
    }

    private static Direction perpendicular(BlockState state, BlockState neighbour) {
        if (!neighbour.isOf(state.getBlock())) return null;
        var turn = neighbour.get(FACING);
        return turn.getAxis() == state.get(FACING).getAxis() ? null : turn;
    }

    /** Read at mesh/shape time so bulk edits don't leave stale joins in the save. */
    public static Layout layout(BlockView world, BlockPos pos, BlockState state) {
        var front = state.get(FACING);
        if (world == null) return new Layout(front, Turn.STRAIGHT, 0, 0);
        var next = perpendicular(state, world.getBlockState(pos.offset(front)));
        if (next != null) {
            var first = next == front.rotateYClockwise() ? front : next;
            return new Layout(first, Turn.INNER, PanellingBlock.insetEighths(world, pos, first),
                    PanellingBlock.insetEighths(world, pos, first.rotateYClockwise()));
        }
        var behind = perpendicular(state, world.getBlockState(pos.offset(front.getOpposite())));
        if (behind != null) {
            return new Layout(behind == front.rotateYClockwise() ? front : behind, Turn.OUTER, 0, 0);
        }
        return new Layout(front, Turn.STRAIGHT, PanellingBlock.insetEighths(world, pos, front), 0);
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
        return layout(world, pos, state).shape();
    }
}
