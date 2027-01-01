package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

import java.util.Locale;

/** Matching sections in one wall plane move together, with one headrail per column. */
public final class BlindBlock extends FurnitureBlock {
    public enum Position implements StringIdentifiable {
        CLOSED, TILTED, RAISED;
        public String asString() { return name().toLowerCase(Locale.ROOT); }

        public Position next() {
            return switch (this) {
                case CLOSED -> RAISED;
                case RAISED -> TILTED;
                case TILTED -> CLOSED;
            };
        }
    }

    public static final EnumProperty<Position> POSITION = EnumProperty.of("position", Position.class);
    private static final VoxelShape[] CLOSED = new VoxelShape[4], TILTED = new VoxelShape[4], HEAD = new VoxelShape[4];

    static {
        for (var side : Direction.Type.HORIZONTAL) {
            int i = side.getHorizontal();
            CLOSED[i] = strip(side, 0, 64);
            HEAD[i] = strip(side, 58, 64);
            TILTED[i] = VoxelShapes.empty();
            for (int y = 2; y < 64; y += 8) TILTED[i] = VoxelShapes.union(TILTED[i], strip(side, y, y + 4));
        }
    }

    private static VoxelShape strip(Direction front, int bottom, int top) {
        return JoineryBlock.box(front, 0, bottom, 0, 64, top, 10);
    }

    public final String wood;

    BlindBlock(Settings settings, String wood) {
        // Collision, opacity and transparency depend only on the block state.
        // Minecraft can cache all three. The live outline still checks the rail.
        super(settings.nonOpaque());
        this.wood = wood;
        setDefaultState(getDefaultState().with(POSITION, Position.CLOSED));
    }

    @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, POSITION);
    }

    @Override public BlockState getPlacementState(ItemPlacementContext context) {
        Direction side = context.getSide();
        var neighbour = context.getWorld().getBlockState(context.getBlockPos().offset(side.getOpposite()));
        if (neighbour.isOf(this)) return neighbour;
        return getDefaultState().with(FACING, side.getAxis().isHorizontal() ? side
                : context.getHorizontalPlayerFacing().getOpposite());
    }

    public static boolean head(BlockView world, BlockPos pos, BlockState state) {
        if (world == null || pos == null) return true;
        var above = world.getBlockState(pos.up());
        return !above.isOf(state.getBlock()) || above.get(FACING) != state.get(FACING);
    }

    public static VoxelShape shadow(BlockState state) {
        int face = state.get(FACING).getHorizontal();
        return switch (state.get(POSITION)) {
            case RAISED -> VoxelShapes.empty();
            case TILTED -> TILTED[face];
            case CLOSED -> CLOSED[face];
        };
    }

    @Override public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        if (state.get(POSITION) == Position.RAISED)
            return head(world, pos, state) ? HEAD[state.get(FACING).getHorizontal()] : VoxelShapes.empty();
        return CLOSED[state.get(FACING).getHorizontal()];
    }

    @Override public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return state.get(POSITION) == Position.CLOSED ? CLOSED[state.get(FACING).getHorizontal()] : VoxelShapes.empty();
    }

    @Override public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        // Only picking needs the position of the top rail.
        return state.get(POSITION) == Position.RAISED ? VoxelShapes.empty() : CLOSED[state.get(FACING).getHorizontal()];
    }

    @Override public boolean isTransparent(BlockState state, BlockView world, BlockPos pos) {
        return state.get(POSITION) == Position.RAISED;
    }

    @Override public int getOpacity(BlockState state, BlockView world, BlockPos pos) {
        return switch (state.get(POSITION)) { case CLOSED -> 15; case TILTED -> 7; case RAISED -> 0; };
    }

    @Override public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        Hand hand = Hand.MAIN_HAND;
        if (player.isSneaking() || !PrimaryUse.available(state, player, hand)) return ActionResult.PASS;
        if (!world.isClient && player instanceof net.minecraft.server.network.ServerPlayerEntity server) {
            return SwitchLights.adjustBlind(server, pos, state.get(POSITION).next())
                    ? ActionResult.CONSUME : ActionResult.FAIL;
        }
        return ActionResult.SUCCESS;
    }
}
