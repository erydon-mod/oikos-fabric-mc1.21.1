package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** One solid top per cell. The apron and legs belong to the exposed perimeter. */
public final class TableBlock extends Block {
    public enum Height implements StringIdentifiable {
        FULL, LOW;

        @Override
        public String asString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static final EnumProperty<Height> HEIGHT = EnumProperty.of("height", Height.class);
    private static final Map<String, VoxelShape[][]> PROFILES = new ConcurrentHashMap<>();
    private final String wood, style;
    private final VoxelShape[][] shapes;

    public TableBlock(Settings settings, String wood, String style) {
        super(settings.nonOpaque().dynamicBounds());
        this.wood = wood;
        this.style = style;
        // Old saves and bare commands still describe a full-height dining table.
        setDefaultState(getDefaultState().with(HEIGHT, Height.FULL));
        shapes = PROFILES.computeIfAbsent(style, TableBlock::profiles);
    }

    private static VoxelShape[][] profiles(String style) {
        var result = new VoxelShape[Height.values().length][256];
        for (int mask = 0; mask < 16; mask++) {
            int possible = possibleCorners(mask);
            for (int corners = possible; ; corners = (corners - 1) & possible) {
                for (var height : Height.values()) {
                    result[height.ordinal()][mask | (corners << 4)] = shape(style, height, mask, corners);
                }
                if (corners == 0) break;
            }
        }
        return result;
    }

    public String wood() { return wood; }
    public String style() { return style; }
    public String path() { return wood + "_" + style + "_table"; }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(HEIGHT);
    }

    public static boolean isFull(BlockState state) {
        return state != null && state.getBlock() instanceof TableBlock && state.get(HEIGHT) == Height.FULL;
    }

    public static boolean isLow(BlockState state) {
        return state != null && state.getBlock() instanceof TableBlock && state.get(HEIGHT) == Height.LOW;
    }

    // Only raise the clicked top. The second, adjacent replacement probe must
    // never silently raise a table behind the one the player is pointing at.
    static boolean canRaise(BlockState state, ItemStack stack, Direction side, boolean direct, boolean sneaking) {
        return !sneaking && direct && side == Direction.UP && isLow(state) && stack.isOf(state.getBlock().asItem());
    }

    @Override
    public boolean canReplace(BlockState state, ItemPlacementContext context) {
        return canRaise(state, context.getStack(), context.getSide(), context.canReplaceExisting(),
                context.shouldCancelInteraction());
    }

    @Override
    @Nullable
    public BlockState getPlacementState(ItemPlacementContext context) {
        var current = context.getWorld().getBlockState(context.getBlockPos());
        if (!current.isOf(this)) return getDefaultState().with(HEIGHT, Height.LOW);
        return canReplace(current, context) ? current.with(HEIGHT, Height.FULL) : null;
    }

    @Override
    public void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState oldState, boolean notify) {
        // The debug stick forces state changes without notifying neighbouring chairs.
        if (world.isClient || !isFull(oldState) || !isLow(state)) return;
        for (var side : Direction.Type.HORIZONTAL) {
            var at = pos.offset(side);
            var seat = world.getBlockState(at);
            if (seat.getBlock() instanceof ChairBlock && seat.get(ChairBlock.HALF) == DoubleBlockHalf.LOWER
                    && seat.get(ChairBlock.FACING) == side.getOpposite() && seat.get(ChairBlock.TUCKED)) {
                world.setBlockState(at, seat.with(ChairBlock.TUCKED, false), Block.NOTIFY_LISTENERS);
            }
        }
    }

    // Query just the immediate neighbours, even on long runs. No join flags
    // to go stale when cells are cloned, pasted or removed by a builder.
    public static int connections(BlockView world, BlockPos pos, BlockState state) {
        if (world == null || pos == null || state == null) return 0;
        int mask = 0;
        for (Direction side : Direction.Type.HORIZONTAL) {
            // Height is the only property, so identity checks finish, style and height together.
            if (world.getBlockState(pos.offset(side)) == state) {
                mask |= 1 << side.getHorizontal();
            }
        }
        return mask;
    }

    public static boolean exposed(int mask, Direction side) {
        return (mask & (1 << side.getHorizontal())) == 0;
    }

    // A missing diagonal only matters if both of its sides are present.
    public static int possibleCorners(int mask) {
        return mask & ((mask >> 1) | ((mask & 1) << 3));
    }

    // The low four bits select the edges. The high four turn the inlay
    // through each inside elbow, indexed by its first clockwise edge.
    public static int layout(BlockView world, BlockState state, BlockPos pos, int mask) {
        int top = mask;
        if (mask == 0) return top;
        for (Direction side : Direction.Type.HORIZONTAL) {
            Direction next = side.rotateYClockwise();
            if (exposed(mask, side) || exposed(mask, next)) continue;
            if (world.getBlockState(pos.offset(side).offset(next)) != state) {
                top |= 16 << side.getHorizontal();
            }
        }
        return top;
    }

    private static VoxelShape shape(String style, Height height, int mask, int corners) {
        boolean low = height == Height.LOW;
        double underside = low ? 7.25 : 15;
        double radius = low ? .5625 : .4375;
        double apron = switch (style) {
            case "gothic" -> low ? 5.09375 : 12.125;
            case "georgian" -> low ? 5.375 : 12.5;
            default -> low ? 6.875 : underside;
        };
        VoxelShape result = createCuboidShape(0, underside, 0, 16, low ? 8 : 16, 16);
        for (Direction side : Direction.Type.HORIZONTAL) {
            Direction next = side.rotateYClockwise();
            boolean inside = (corners & (1 << side.getHorizontal())) != 0;
            if (inside || (exposed(mask, side) && exposed(mask, next))) {
                double x = 8 + 7.25 * (side.getOffsetX() + next.getOffsetX());
                double z = 8 + 7.25 * (side.getOffsetZ() + next.getOffsetZ());
                result = VoxelShapes.union(result, createCuboidShape(
                        x-radius, 0, z-radius, x+radius, underside, z+radius));
            }
            if (exposed(mask, side) && apron < underside) {
                int x = 8 + 7 * side.getOffsetX(), z = 8 + 7 * side.getOffsetZ();
                int dx = side.getOffsetX() == 0 ? 8 : 0;
                int dz = side.getOffsetZ() == 0 ? 8 : 0;
                result = VoxelShapes.union(result, createCuboidShape(
                        Math.max(0, x-dx-.75), apron, Math.max(0, z-dz-.75),
                        Math.min(16, x+dx+.75), underside, Math.min(16, z+dz+.75)));
            }
        }
        return result.simplify();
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
        return shapes[state.get(HEIGHT).ordinal()][layout(world, state, pos, connections(world, pos, state))];
    }
}
