package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.Waterloggable;
import net.minecraft.fluid.Fluid;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.WorldAccess;
import org.jetbrains.annotations.Nullable;

/** Wood veneers, upright boards and square corner posts share an eighth-block pitch. */
public class WoodLayerBlock extends Block implements Waterloggable {
    public enum Kind { HORIZONTAL, VERTICAL, SLICE }

    public static final IntProperty LAYERS = Properties.LAYERS;
    public static final BooleanProperty TOP = BooleanProperty.of("top");
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    public static final BooleanProperty WATERLOGGED = Properties.WATERLOGGED;

    private static final VoxelShape[][] HORIZONTAL = new VoxelShape[2][8];
    private static final VoxelShape[][] VERTICAL = new VoxelShape[4][8];
    private static final VoxelShape[][] SLICE = new VoxelShape[4][8];

    static {
        for (int i = 0; i < 8; i++) {
            int d = 2 * (i + 1);
            HORIZONTAL[0][i] = createCuboidShape(0, 0, 0, 16, d, 16);
            HORIZONTAL[1][i] = createCuboidShape(0, 16 - d, 0, 16, 16, 16);
            for (var anchor : Direction.Type.HORIZONTAL) {
                int x = anchor == Direction.EAST ? 16 - d : 0;
                int z = anchor == Direction.SOUTH ? 16 - d : 0;
                boolean alongX = anchor.getAxis() == Direction.Axis.X;
                int index = anchor.getHorizontal();
                VERTICAL[index][i] = createCuboidShape(x, 0, z, alongX ? x + d : 16, 16, alongX ? 16 : z + d);
                // Corner labels run clockwise from NORTH = north-west.
                if (anchor == Direction.SOUTH) x = 16 - d;
                if (anchor == Direction.WEST) z = 16 - d;
                SLICE[index][i] = createCuboidShape(x, 0, z, x + d, 16, z + d);
            }
        }
    }

    private final Kind kind;

    static WoodLayerBlock create(Settings settings, Kind kind) {
        return kind == Kind.HORIZONTAL ? new WoodLayerBlock(settings, kind) : new Upright(settings, kind);
    }

    private WoodLayerBlock(Settings settings, Kind kind) {
        super(settings.nonOpaque());
        this.kind = kind;
        var state = getDefaultState().with(LAYERS, 1).with(WATERLOGGED, false);
        setDefaultState(kind == Kind.HORIZONTAL ? state.with(TOP, false) : state.with(FACING, Direction.NORTH));
    }

    private static final class Upright extends WoodLayerBlock {
        Upright(Settings settings, Kind kind) {
            super(settings, kind);
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(LAYERS, FACING, WATERLOGGED);
        }
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(LAYERS, TOP, WATERLOGGED);
    }

    public Kind kind() {
        return kind;
    }

    @Override
    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        int index = state.get(LAYERS) - 1;
        return switch (kind) {
            case HORIZONTAL -> HORIZONTAL[state.get(TOP) ? 1 : 0][index];
            case VERTICAL -> VERTICAL[state.get(FACING).getHorizontal()][index];
            case SLICE -> SLICE[state.get(FACING).getHorizontal()][index];
        };
    }

    @Nullable
    BlockState grow(BlockState state, Direction side, ItemStack item, boolean direct, boolean sneaking) {
        // Vanilla also probes the adjacent cell when the clicked face cannot grow.
        int layers = state.get(LAYERS);
        if (sneaking || !direct || layers == 8 || !item.isOf(asItem())) return null;
        if (kind == Kind.HORIZONTAL) {
            if (side.getAxis().isHorizontal()) return null;
        } else {
            var exposed = state.get(FACING).getOpposite();
            if (side != exposed && !(kind == Kind.SLICE && side == exposed.rotateYCounterclockwise())) return null;
        }
        var next = state.with(LAYERS, layers + 1);
        return layers == 7 ? next.with(WATERLOGGED, false) : next;
    }

    @Nullable
    private BlockState grow(BlockState state, ItemPlacementContext context) {
        return grow(state, context.getSide(), context.getStack(), context.canReplaceExisting(),
                context.shouldCancelInteraction());
    }

    @Override
    public boolean canReplace(BlockState state, ItemPlacementContext context) {
        return grow(state, context) != null;
    }

    @Override
    @Nullable
    public BlockState getPlacementState(ItemPlacementContext context) {
        var world = context.getWorld();
        var pos = context.getBlockPos();
        var current = world.getBlockState(pos);
        if (current.isOf(this)) return grow(current, context);
        var side = context.getSide();
        return placement(side, context.getHorizontalPlayerFacing(), context.getHitPos().subtract(Vec3d.of(pos)),
                world.getBlockState(pos.offset(side.getOpposite())), world.getFluidState(pos).getFluid() == Fluids.WATER);
    }

    BlockState placement(Direction side, Direction player, Vec3d hit, BlockState support, boolean water) {
        var state = getDefaultState().with(WATERLOGGED, water);
        boolean lateral = side.getAxis().isHorizontal();
        if (kind == Kind.HORIZONTAL) return state.with(TOP, lateral ? hit.y > .5 : side == Direction.DOWN);
        if (!lateral && support.getBlock() instanceof WoodLayerBlock board && board.kind == kind) {
            return state.with(FACING, support.get(FACING));
        }
        if (kind == Kind.VERTICAL) return state.with(FACING, lateral ? side.getOpposite() : player);
        boolean east = side.getAxis() == Direction.Axis.X ? side == Direction.WEST : hit.x >= .5;
        boolean south = side.getAxis() == Direction.Axis.Z ? side == Direction.NORTH : hit.z >= .5;
        if (south) return state.with(FACING, east ? Direction.SOUTH : Direction.WEST);
        return state.with(FACING, east ? Direction.EAST : Direction.NORTH);
    }

    @Override
    public BlockState rotate(BlockState state, BlockRotation rotation) {
        return kind == Kind.HORIZONTAL ? state : state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, BlockMirror mirror) {
        if (kind == Kind.HORIZONTAL || mirror == BlockMirror.NONE) return state;
        var face = mirror.apply(state.get(FACING));
        return state.with(FACING, kind == Kind.SLICE ? face.rotateYClockwise() : face);
    }

    @Override
    public boolean canFillWithFluid(net.minecraft.entity.player.PlayerEntity player, BlockView world, BlockPos pos, BlockState state, Fluid fluid) {
        return state.get(LAYERS) < 8 && Waterloggable.super.canFillWithFluid(player, world, pos, state, fluid);
    }

    @Override
    public FluidState getFluidState(BlockState state) {
        return state.get(WATERLOGGED) ? Fluids.WATER.getStill(false) : super.getFluidState(state);
    }

    @Override
    public BlockState getStateForNeighborUpdate(BlockState state, Direction side, BlockState neighbour,
                                                WorldAccess world, BlockPos pos, BlockPos neighbourPos) {
        if (state.get(WATERLOGGED)) world.scheduleFluidTick(pos, Fluids.WATER, Fluids.WATER.getTickRate(world));
        return state;
    }
}
