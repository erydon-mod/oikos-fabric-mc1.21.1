package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import net.minecraft.world.WorldView;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/** One item per suspended cell. Adding a section moves the light body to the new bottom. */
public class CeilingLightBlock extends PictureLightBlock {
    public enum Part implements StringIdentifiable {
        SINGLE, TOP, ROD, BOTTOM;

        @Override
        public String asString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static final EnumProperty<Part> PART = EnumProperty.of("part", Part.class);
    private static final ThreadLocal<Boolean> SYNCING = ThreadLocal.withInitial(() -> false);

    public CeilingLightBlock(Settings settings, LightFixture fixture) {
        super(settings, fixture);
        if (!fixture.pendant()) throw new IllegalArgumentException("Only pendants can be extended");
        setDefaultState(getDefaultState().with(PART, Part.SINGLE));
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        super.appendProperties(builder);
        builder.add(PART);
    }

    BlockState join(BlockState state, BlockState above, BlockState below) {
        if (above.isOf(this)) return state.with(PART, below.isOf(this) ? Part.ROD : Part.BOTTOM);
        return state.with(PART, below.isOf(this) ? Part.TOP : Part.SINGLE);
    }

    @Override
    @Nullable
    public BlockState getPlacementState(ItemPlacementContext context) {
        var state = super.getPlacementState(context);
        if (state == null) return null;
        var pos = context.getBlockPos();
        var world = context.getWorld();
        var above = world.getBlockState(pos.up());
        return join(above.isOf(this) ? above : state, above, world.getBlockState(pos.down()));
    }

    @Override
    public boolean canPlaceAt(BlockState state, WorldView world, BlockPos pos) {
        if (!world.getBlockState(pos.up()).isOf(this) && !super.canPlaceAt(state, world, pos)) return false;
        // A wide bowl or wheel can also cross diagonally.
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            if (dx == 0 && dz == 0 || !projects(state, -dx, -dz)) continue;
            var next = pos.add(dx, 0, dz);
            var other = world.getBlockState(next);
            if (other.isAir()) continue;
            if (VoxelShapes.matchesAnywhere(state.getOutlineShape(world, pos),
                    other.getOutlineShape(world, next).offset(dx, 0, dz), BooleanBiFunction.AND)) return false;
        }
        return true;
    }

    @Override
    public BlockState getStateForNeighborUpdate(BlockState state, Direction side, BlockState neighbour,
                                                WorldAccess world, BlockPos pos, BlockPos neighbourPos) {
        if (side.getAxis().isHorizontal()) return state;
        if (side == Direction.UP && !neighbour.isOf(this) && !supports(neighbour, world, neighbourPos, Direction.DOWN)) {
            return Blocks.AIR.getDefaultState();
        }
        return join(state, side == Direction.UP ? neighbour : world.getBlockState(pos.up()),
                side == Direction.DOWN ? neighbour : world.getBlockState(pos.down()));
    }

    @Override
    public void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState oldState, boolean notify) {
        if (world.isClient || !oldState.isOf(this) || SYNCING.get()) return;
        if (state.get(FACING) == oldState.get(FACING) && state.get(LIT) == oldState.get(LIT)
                && large(state) == large(oldState)) return;
        // Right-click switching and forced debug-stick changes share the same update path.
        // Walk once in each direction, avoiding recursion on very long chains.
        SYNCING.set(true);
        try {
            for (var direction : Direction.Type.VERTICAL) {
                var cursor = pos.mutableCopy();
                while (true) {
                    cursor.move(direction);
                    var current = world.getBlockState(cursor);
                    if (!current.isOf(this)) break;
                    var updated = current.with(FACING, state.get(FACING)).with(LIT, state.get(LIT)).with(SIZE, state.get(SIZE));
                    if (updated != current) world.setBlockState(cursor, updated, Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
                }
            }
        } finally {
            SYNCING.remove();
        }
    }
}
