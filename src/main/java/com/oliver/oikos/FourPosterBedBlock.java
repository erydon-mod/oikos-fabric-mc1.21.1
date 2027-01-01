package com.oliver.oikos;

import net.minecraft.block.BedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockRenderType;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.enums.BedPart;
import net.minecraft.block.piston.PistonBehavior;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.util.ActionResult;
import net.minecraft.util.DyeColor;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;

import static net.minecraft.block.enums.BedPart.FOOT;
import static net.minecraft.block.enums.BedPart.HEAD;
import static com.oliver.oikos.BedroomFurniture.matches;

/** One two-by-three vertical slice per sleeping place. The frame is shared at any width. */
public final class FourPosterBedBlock extends BedBlock implements BedroomFurniture {
    public static final IntProperty SECTION = IntProperty.of("section", 0, 2);
    public static final EnumProperty<SilkColour> BEDDING = SilkColour.legacyProperty("bedding");
    private static final Map<String, VoxelShape[][][][]> PROFILES = new ConcurrentHashMap<>();
    private final String wood, style;
    private final VoxelShape[][][][] shapes;

    public FourPosterBedBlock(Settings settings, String wood, String style) {
        super(DyeColor.WHITE, settings.nonOpaque().dynamicBounds().suffocates((state, world, pos) -> false)
                .pistonBehavior(PistonBehavior.DESTROY));
        this.wood = wood;
        this.style = style;
        setDefaultState(getDefaultState().with(SECTION, 0).with(BEDDING, SilkColour.forStyle(style)));
        shapes = PROFILES.computeIfAbsent(style, FourPosterBedBlock::profiles);
    }

    public String wood() { return wood; }
    public String style() { return style; }
    public String path() { return wood + "_" + style + "_four_poster_bed"; }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        super.appendProperties(builder);
        builder.add(SECTION, BEDDING);
    }

    // BedBlock supplies vanilla sleep, waking, respawn and dimension checks. Its
    // block entity only serves the vanilla bed renderer. Oikos bakes static meshes.
    @Override
    @Nullable
    public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return null;
    }

    @Override
    public BlockRenderType getRenderType(BlockState state) {
        return BlockRenderType.MODEL;
    }

    private static VoxelShape[][][][] profiles(String style) {
        var shapes = new VoxelShape[Run.values().length][2][3][4];
        for (var run : Run.values()) for (var part : BedPart.values()) {
            int centre = run == Run.LEFT ? -64 : run == Run.RIGHT ? 64 : 0;
            for (int level = 0; level < 3; level++) for (var facing : Direction.Type.HORIZONTAL) {
                var shape = new BedroomShape(facing.getOpposite(), centre, level * 64, part == HEAD ? -32 : 32);
                addFrame(shape, style, run == Run.SINGLE ? 32 : 96);
                shapes[run.ordinal()][part.ordinal()][level][facing.getHorizontal()] = shape.build();
            }
        }
        return shapes;
    }

    private static void addFrame(BedroomShape shape, String style, int half) {
        boolean modern = style.equals("modern");
        boolean gothic = style.equals("gothic");
        int deck = modern ? 17 : gothic ? 22 : 23;
        int board = modern ? 65 : gothic ? 121 : 86;
        int post = modern ? 137 : gothic ? 155 : 152;
        int depth = modern ? 5 : 8;
        int width = half - 1;
        int end = 63;
        int rail = modern ? 133 : gothic ? 136 : 135;
        int crest = modern ? 137 : gothic ? 150 : 142;
        // Mattress and boards. No box bridges the open space above the bed.
        shape.box(-width, deck - 8, -58, width, deck + 14, 58);
        shape.box(-width, deck - 8, -end, width, board, -end + depth);
        shape.box(-width, deck - 8, end - depth, width, modern ? deck : gothic ? 38 : 36, end);
        for (int side : new int[]{-1, 1}) {
            int x = side * width - (side > 0 ? depth : 0);
            int z = side * end - (side > 0 ? depth : 0);
            shape.box(x, 0, -end, x + depth, post, -end + depth);
            shape.box(x, 0, end - depth, x + depth, post, end);
            shape.box(x, rail, -end, x + depth, crest, end);
            shape.box(-width, rail, z, width, crest, z + depth);
        }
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
        return shapes[BedroomFurniture.run(world, pos, state).ordinal()][state.get(PART).ordinal()]
                [state.get(SECTION)][state.get(FACING).getHorizontal()];
    }

    @Override
    @Nullable
    public BlockState getPlacementState(ItemPlacementContext context) {
        var state = placement(context.getWorld(), context.getBlockPos(), context.getHorizontalPlayerFacing(),
                context.getSide());
        return extensions(context.getBlockPos(), state,
                (at, piece) -> BedroomItem.canExtend(context, at, piece)) ? state : null;
    }

    BlockState placement(BlockView world, BlockPos pos, Direction facing, Direction side) {
        var part = FOOT;
        if (side.getAxis().isHorizontal()) {
            var clicked = world.getBlockState(pos.offset(side.getOpposite()));
            if (clicked.isOf(this) && clicked.get(SECTION) == 0 && clicked.get(FACING).getAxis() != side.getAxis()) {
                facing = clicked.get(FACING);
                part = clicked.get(PART);
            }
        }
        var state = getDefaultState().with(FACING, facing).with(PART, part);
        // Prefer the clicked side if the new bed could join either neighbour.
        var right = facing.rotateYClockwise();
        var first = side == right ? right.getOpposite() : right;
        for (var toward : new Direction[]{first, first.getOpposite()}) {
            var neighbor = world.getBlockState(pos.offset(toward));
            if (matches(state, neighbor)) return state.with(BEDDING, neighbor.get(BEDDING));
        }
        return state;
    }

    /** Check and place exactly the same five additional pieces, even when starting at the head. */
    static boolean extensions(BlockPos pos, BlockState state, BiPredicate<BlockPos, BlockState> visit) {
        var other = pos.offset(getOppositePartDirection(state));
        for (int level = 0; level < 3; level++) {
            var piece = state.with(SECTION, level);
            if (level > 0 && !visit.test(pos.up(level), piece)) return false;
            if (!visit.test(other.up(level), piece.cycle(PART))) return false;
        }
        return true;
    }

    @Override
    public void onPlaced(World world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        // BedroomItem already installed all six cells. The vanilla implementation
        // assumes the clicked end was the foot and would add a spurious head.
    }

    // All six cells per sleeping place share the linen. Occupancy remains local.
    // Preflight the entire mattress before touching a single cell, including
    // both ends of each neighbouring bed and its canopy.
    static boolean dress(WorldAccess world, BlockPos pos, BlockState state,
                         java.util.function.Predicate<BlockPos> allowed) {
        var base = pos.down(state.get(SECTION));
        var root = state.with(SECTION, 0);
        var side = root.get(FACING).rotateYClockwise();
        var changes = new java.util.LinkedHashMap<BlockPos, BlockState>();
        BiPredicate<BlockPos, BlockState> check = (at, piece) -> {
            if (!allowed.test(at)) return false;
            var current = world.getBlockState(at);
            if (!matches(piece, current)) return false;
            if (current.get(BEDDING) != piece.get(BEDDING)) changes.put(at, current);
            return true;
        };
        if (!check.test(base, root) || !extensions(base, root, check)) return false;
        for (var dir : new Direction[]{side, side.getOpposite()}) {
            for (var at = base.offset(dir); ; at = at.offset(dir)) {
                if (world instanceof World level && !level.isChunkLoaded(at)) return false;
                if (!matches(root, world.getBlockState(at))) break;
                if (!check.test(at, root) || !extensions(at, root, check)) return false;
            }
        }
        final int flags = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
        var changed = new java.util.ArrayList<BlockPos>();
        for (var entry : changes.entrySet()) {
            var at = entry.getKey();
            var previous = entry.getValue();
            if (world.getBlockState(at) != previous
                    || !world.setBlockState(at, previous.with(BEDDING, root.get(BEDDING)), flags)) {
                for (var revert : changed) {
                    var old = changes.get(revert);
                    if (world.getBlockState(revert) == old.with(BEDDING, root.get(BEDDING))) {
                        world.setBlockState(revert, old, flags);
                    }
                }
                return false;
            }
            changed.add(at);
        }
        return true;
    }

    @Override
    public BlockState getStateForNeighborUpdate(BlockState state, Direction side, BlockState neighbor,
                                                WorldAccess world, BlockPos pos, BlockPos neighborPos) {
        if (side.getAxis().isVertical()) {
            int level = state.get(SECTION) + side.getOffsetY();
            return level < 0 || level > 2 || matches(state.with(SECTION, level), neighbor)
                    ? state : Blocks.AIR.getDefaultState();
        }
        if (side == getOppositePartDirection(state)) {
            if (!matches(state.cycle(PART), neighbor)) return Blocks.AIR.getDefaultState();
            // Only the mattress carries occupancy, independently for each sleeping place.
            return state.get(SECTION) == 0 ? state.with(OCCUPIED, neighbor.get(OCCUPIED)) : state;
        }
        return state;
    }

    @Override
    public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        Hand hand = Hand.MAIN_HAND;
        if (!PrimaryUse.available(state, player, hand)) return ActionResult.PASS;
        var base = pos.down(state.get(SECTION));
        var mattress = world.getBlockState(base);
        if (!matches(state.with(SECTION, 0), mattress)) return ActionResult.PASS;
        return super.onUse(mattress, world, base, player, hit);
    }

    @Override
    public BlockState onBreak(World world, BlockPos pos, BlockState state, PlayerEntity player) {
        // Vanilla already handles creative breaks at mattress level. For posts
        // and rails remove the only loot-bearing piece before updates cascade.
        if (!world.isClient && player.isCreative() && state.get(SECTION) > 0) {
            var head = pos.down(state.get(SECTION));
            if (state.get(PART) == FOOT) head = head.offset(state.get(FACING));
            if (matches(state.with(SECTION, 0).with(PART, HEAD), world.getBlockState(head))) {
                world.setBlockState(head, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL | Block.SKIP_DROPS);
            }
        }
        return super.onBreak(world, pos, state, player);
    }
}
