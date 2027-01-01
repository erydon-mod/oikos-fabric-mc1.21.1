package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.EntityShapeContext;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.Waterloggable;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.BlockStateComponent;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Hand;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import org.jetbrains.annotations.Nullable;

/** A single wall keeps its original growth direction and saved profile.
 * A return shares the wood, thickness and inlay of the block it joins. */
public class PanellingBlock extends FurnitureBlock implements Waterloggable {
    public enum Part implements StringIdentifiable {
        SINGLE("single"), BOTTOM("bottom"), TOP("top"), DADO("dado"),
        EXTRA("extra"), MIDDLE("middle"), CROWN("crown");

        private final String name;

        Part(String name) {
            this.name = name;
        }

        @Override
        public String asString() {
            return name;
        }

        public boolean hasAbove() {
            return this == BOTTOM || this == DADO || this == EXTRA || this == MIDDLE;
        }

        public boolean hasBelow() {
            return this == TOP || this == EXTRA || this == MIDDLE || this == CROWN;
        }
    }

    // Doors use only the seven original profiles.
    public static final EnumProperty<Part> PART = EnumProperty.of("part", Part.class);
    static final EnumProperty<PanelFaces.Layout> LAYOUT = EnumProperty.of("part", PanelFaces.Layout.class);
    public static final BooleanProperty INLAY = CabinetBlock.INLAY;
    public static final IntProperty LAYERS = Properties.LAYERS;
    public static final BooleanProperty WATERLOGGED = Properties.WATERLOGGED;

    public static int bit(Direction side) {
        return switch (side) {
            case NORTH -> 1;
            case SOUTH -> 2;
            case EAST -> 4;
            case WEST -> 8;
            case UP -> 16;
            case DOWN -> 32;
        };
    }

    public static int faceMask(BlockState state) {
        return state.getBlock() instanceof PanellingBlock
                ? state.get(LAYOUT).masks[state.get(FACING).getHorizontal()] : 0;
    }

    public static boolean covers(BlockState state, Direction side) {
        return (faceMask(state) & bit(side)) != 0;
    }

    public static boolean singleWall(BlockState state) {
        return state.getBlock() instanceof PanellingBlock && state.get(LAYOUT).part != null;
    }

    public static BlockState withFaces(BlockState state, int mask) {
        return PanelFaces.withMask(state, mask);
    }

    public static Part storedPart(BlockState state) {
        return singleWall(state) ? state.get(LAYOUT).part : Part.SINGLE;
    }

    public static BlockState withPart(BlockState state, Part part) {
        return PanelFaces.withProfile(state, part);
    }

    private final String wood, style;

    static PanellingBlock create(Settings settings, String wood, String style) {
        return switch (style) {
            case "georgian", "gothic" -> new Inlaid(settings, wood, style);
            default -> new PanellingBlock(settings, wood, style);
        };
    }

    private PanellingBlock(Settings settings, String wood, String style) {
        super(settings.nonOpaque().dynamicBounds());
        this.wood = wood;
        this.style = style;
        setDefaultState(getDefaultState().with(FACING, Direction.NORTH).with(LAYOUT, PanelFaces.Layout.SINGLE)
                .with(LAYERS, 1).with(WATERLOGGED, false));
    }

    private static final class Inlaid extends PanellingBlock {
        private Inlaid(Settings settings, String wood, String style) {
            super(settings, wood, style);
            setDefaultState(getDefaultState().with(INLAY, true));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            super.appendProperties(builder);
            builder.add(INLAY);
        }
    }

    public String wood() {
        return wood;
    }

    public String style() {
        return style;
    }

    /** Distance from an adjacent fitting to the exposed face, measured in layers. */
    public static int insetEighths(BlockView world, BlockPos pos, Direction front) {
        return insetEighths(world.getBlockState(pos.offset(front.getOpposite())), front);
    }

    @Nullable
    public static Direction panelFace(BlockState wall, Direction front) {
        if (covers(wall, front)) return front;
        return covers(wall, front.getOpposite()) ? front.getOpposite() : null;
    }

    public static int insetEighths(BlockState wall, Direction front) {
        return panelFace(wall, front) == front.getOpposite() ? 8 - wall.get(LAYERS) : 0;
    }

    public static boolean inlay(BlockState state) {
        return state.contains(INLAY) && state.get(INLAY);
    }

    /** Shared by the carved mesh and the switches seated on it. Preserve the
     * first 2.5 texels, compressing deeper cuts to fit both faces of thin walls. */
    public static float recess(float z, int layers, boolean inlay) {
        if (layers >= 3 || z <= 2.5f / 64) return z;
        float scale = layers == 1 ? .21875f : .90625f;
        float cut = 2.5f / 64 + (z - 2.5f / 64) * scale;
        if (!inlay) return cut;
        // Only the five original veneer planes in the frozen OIK1 bank
        // use the old clearance under thin-wall compression. New profiles
        // must fit the substrate instead of inheriting a depth adjustment.
        float units = z * 16384;
        boolean legacy = units == 922 || units == 1016 || units == 1018 || units == 1390 || units == 1976;
        return legacy ? cut - (1 - scale) / 1024 : cut;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, LAYOUT, LAYERS, WATERLOGGED);
    }

    @Override
    public BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, BlockMirror mirror) {
        return PanelFaces.mirrored(state, mirror);
    }

    @Override
    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        // Offer ERYDON's central aiming post only while building. Otherwise
        // the empty corner stays clear for selecting switches and lights.
        boolean building = context.isHolding(asItem()) || context instanceof EntityShapeContext entities
                && entities.getEntity() instanceof PlayerEntity player && player.getOffHandStack().isOf(asItem());
        return PanelFaces.shape(state, building);
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return PanelFaces.shape(state, false);
    }

    @Override
    public FluidState getFluidState(BlockState state) {
        return state.get(WATERLOGGED) ? Fluids.WATER.getStill(false) : super.getFluidState(state);
    }

    // Only the hit axis disambiguates the supporting surface at an edge.
    // A face on a neighbouring block covers the boundary touching that block.
    // An interior hit (including the post) selects the side the player hit.
    static Direction requestedFace(BlockPos pos, Direction side, Vec3d hit) {
        double coordinate = switch (side.getAxis()) {
            case X -> hit.x - pos.getX();
            case Y -> hit.y - pos.getY();
            case Z -> hit.z - pos.getZ();
        };
        int boundary = side.getDirection() == Direction.AxisDirection.POSITIVE ? 0 : 1;
        return Math.abs(coordinate - boundary) <= .001 ? side.getOpposite() : side;
    }

    @Nullable
    static BlockState edit(BlockState state, Direction face, ItemStack stack, boolean direct, boolean sneaking) {
        if (!stack.isOf(state.getBlock().asItem())) return null;
        if (sneaking) {
            // The second replaceability probe can target a different block.
            int layers = state.get(LAYERS);
            return direct && layers < 8 ? state.with(LAYERS, layers + 1) : null;
        }
        return covers(state, face) ? null : withFaces(state, faceMask(state) | bit(face));
    }

    @Nullable
    private static BlockState edit(BlockState state, ItemPlacementContext context) {
        return edit(state, requestedFace(context.getBlockPos(), context.getSide(), context.getHitPos()),
                context.getStack(), context.canReplaceExisting(),
                context.getPlayer() != null && context.getPlayer().isSneaking());
    }

    @Override
    public boolean canReplace(BlockState state, ItemPlacementContext context) {
        return edit(state, context) != null;
    }

    @Override
    @Nullable
    public BlockState getPlacementState(ItemPlacementContext context) {
        var world = context.getWorld();
        var pos = context.getBlockPos();
        var current = world.getBlockState(pos);
        if (current.isOf(this)) {
            var next = edit(current, context);
            return next == null ? null : join(next, world.getBlockState(pos.down()), world.getBlockState(pos.up()));
        }
        var face = requestedFace(pos, context.getSide(), context.getHitPos());
        return placement(world, pos, face, context.getHorizontalPlayerFacing(), context.getStack());
    }

    BlockState placement(BlockView world, BlockPos pos, Direction face, Direction playerFacing, ItemStack stack) {
        var placed = withFaces(getDefaultState().with(FACING, playerFacing.getOpposite()), bit(face))
                .with(WATERLOGGED, world.getFluidState(pos).getFluid() == Fluids.WATER);
        var tag = stack.get(DataComponentTypes.BLOCK_STATE);
        if (tag != null) {
            placed = placed.with(FACING, FACING.parse(tag.properties().getOrDefault("facing", "")).orElse(placed.get(FACING)))
                    .with(LAYOUT, LAYOUT.parse(tag.properties().getOrDefault("part", "")).orElse(placed.get(LAYOUT)))
                    .with(LAYERS, LAYERS.parse(tag.properties().getOrDefault("layers", "")).orElse(1));
            if (placed.contains(INLAY)) placed = placed.with(INLAY, INLAY.parse(tag.properties().getOrDefault("inlay", "")).orElse(true));
        }
        var below = world.getBlockState(pos.down());
        placed = join(placed, below, world.getBlockState(pos.up()));
        // A new head inherits the decoration of its foot.
        if (placed.contains(INLAY) && (storedPart(placed) == Part.TOP || storedPart(placed) == Part.CROWN)) {
            return placed.with(INLAY, below.get(INLAY));
        }
        return placed;
    }

    public static ItemStack copyPanel(BlockState state) {
        var stack = new ItemStack(state.getBlock());
        var properties = BlockStateComponent.DEFAULT.with(FACING, state)
                .with(LAYOUT, state).with(LAYERS, state);
        if (state.contains(INLAY)) properties = properties.with(INLAY, state);
        stack.set(DataComponentTypes.BLOCK_STATE, properties);
        return stack;
    }

    /** Stored column runs are uniform. Different layouts can still join on
     * individual sides, selected when those faces are emitted. */
    public static boolean matches(BlockState state, BlockState other) {
        if (!other.isOf(state.getBlock()) || !state.get(LAYERS).equals(other.get(LAYERS))) return false;
        if (!singleWall(state) || !singleWall(other)) return faceMask(state) == faceMask(other);
        return state.get(FACING) == other.get(FACING) || state.get(LAYERS) == 8
                && state.get(FACING).getAxis() == other.get(FACING).getAxis();
    }

    public static boolean matchesFace(BlockState state, BlockState other, Direction side) {
        if (!other.isOf(state.getBlock()) || !state.get(LAYERS).equals(other.get(LAYERS))) return false;
        int sides = bit(side);
        if (state.get(LAYERS) == 8) sides |= bit(side.getOpposite());
        return (faceMask(state) & sides) != 0 && (faceMask(other) & sides) != 0;
    }

    private static boolean connected(BlockState lower, BlockState upper, Direction face) {
        return matchesFace(lower, upper, face) && !covers(lower, Direction.UP) && !covers(upper, Direction.DOWN);
    }

    // A return can have a different height on each wall. Only the two nearest
    // cells in each direction can change a face's role, even on a very tall run.
    public static Part profile(BlockView world, BlockPos pos, BlockState state, Direction side) {
        if (side.getAxis().isVertical()) return Part.SINGLE;
        if (world == null || pos == null) return storedPart(state);
        var below = world.getBlockState(pos.down());
        var above = world.getBlockState(pos.up());
        boolean down = connected(below, state, side), up = connected(state, above, side);
        var lower = down && !up ? world.getBlockState(pos.down(2)) : null;
        var higher = up ? world.getBlockState(pos.up(2)) : null;
        if (singleWall(state) && (!down || singleWall(below)) && (!up || singleWall(above))
                && !multiNeighbour(state, lower) && !multiNeighbour(state, higher)) return storedPart(state);
        return role(down, up, lower != null && connected(lower, below, side),
                higher != null && connected(above, higher, side));
    }

    private static boolean multiNeighbour(BlockState state, @Nullable BlockState other) {
        return other != null && other.isOf(state.getBlock()) && !singleWall(other);
    }

    public static boolean inlay(BlockView world, BlockPos pos, BlockState state, Direction side) {
        if (!state.contains(INLAY)) return false;
        if (world != null && pos != null && side.getAxis().isHorizontal()) {
            var above = world.getBlockState(pos.up());
            if (connected(state, above, side) && !connected(above, world.getBlockState(pos.up(2)), side)) {
                return inlay(above);
            }
        }
        return inlay(state);
    }

    @Override
    public BlockState getStateForNeighborUpdate(BlockState state, Direction side, BlockState neighbour,
                                                WorldAccess world, BlockPos pos, BlockPos neighbourPos) {
        if (state.get(WATERLOGGED)) world.scheduleFluidTick(pos, Fluids.WATER, Fluids.WATER.getTickRate(world));
        if (side.getAxis() != Direction.Axis.Y || !singleWall(state)) return state;
        return join(state, world.getBlockState(pos.down()), world.getBlockState(pos.up()));
    }

    public static BlockState join(BlockState state, BlockState below, BlockState above) {
        if (!singleWall(state)) return state;
        boolean down = matches(state, below), up = matches(state, above);
        return select(state, above, down, up, down && storedPart(below).hasBelow(), up && storedPart(above).hasAbove());
    }

    private static Part role(boolean down, boolean up, boolean twoBelow, boolean twoAbove) {
        if (!down && !up) return Part.SINGLE;
        if (!down) return twoAbove ? Part.DADO : Part.BOTTOM;
        if (!up) return twoBelow ? Part.CROWN : Part.TOP;
        return twoAbove ? Part.EXTRA : Part.MIDDLE;
    }

    static BlockState select(BlockState state, BlockState above, boolean down, boolean up,
                             boolean twoBelow, boolean twoAbove) {
        var part = role(down, up, twoBelow, twoAbove);
        if (state.getBlock() instanceof PanelDoorBlock) return state.with(PART, part);
        if (!singleWall(state)) return state;
        var joined = withPart(state, part);
        if (state.contains(INLAY) && (part == Part.BOTTOM || part == Part.MIDDLE)) {
            return joined.with(INLAY, above.get(INLAY));
        }
        return joined;
    }

    @Nullable
    static BlockPos partner(BlockView world, BlockPos pos, BlockState state) {
        if (!singleWall(state)) return null;
        return partner(world, pos, state, state.get(FACING).getOpposite());
    }

    @Nullable
    private static BlockPos partner(BlockView world, BlockPos pos, BlockState state, Direction face) {
        Part part = profile(world, pos, state, face);
        Part mate = switch (part) {
            case BOTTOM -> Part.TOP;
            case TOP -> Part.BOTTOM;
            case MIDDLE -> Part.CROWN;
            case CROWN -> Part.MIDDLE;
            default -> null;
        };
        if (mate == null) return null;
        var other = part == Part.BOTTOM || part == Part.MIDDLE ? pos.up() : pos.down();
        var candidate = world.getBlockState(other);
        return matchesFace(state, candidate, face) && profile(world, other, candidate, face) == mate ? other : null;
    }

    private static boolean rejoin(World world, BlockPos pos, BlockState state) {
        var joined = join(state, world.getBlockState(pos.down()), world.getBlockState(pos.up()));
        return joined != state && world.setBlockState(pos, joined, Block.NOTIFY_LISTENERS);
    }

    @Override
    public void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState oldState, boolean notify) {
        if (world.isClient) return;
        // The debug stick uses FORCE_STATE. Restore the edited cell's role,
        // or refresh its old and new neighbours if the role stayed the same.
        // Each actual role change propagates through normal vertical updates.
        if (oldState.isOf(this) && (faceMask(oldState) != faceMask(state)
                || !oldState.get(LAYERS).equals(state.get(LAYERS)))) {
            if (rejoin(world, pos, state)) return;
            for (var side : Direction.Type.VERTICAL) {
                var at = pos.offset(side);
                var neighbour = world.getBlockState(at);
                if (matches(oldState, neighbour) || matches(state, neighbour)) rejoin(world, at, neighbour);
            }
        }
        // Check the resulting pair even when editing part or facing brings
        // the two halves back together.
        if (!state.contains(INLAY)) return;
        BlockPos other = partner(world, pos, state);
        if (other == null) return;
        var previous = world.getBlockState(other);
        if (previous.get(INLAY) != state.get(INLAY)) {
            world.setBlockState(other, previous.with(INLAY, state.get(INLAY)), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
        }
    }

    public static boolean hasVeneer(BlockState state) {
        if (!(state.getBlock() instanceof Inlaid panel)) return false;
        Part part = storedPart(state);
        return panel.style().equals("gothic") || part != Part.DADO && part != Part.EXTRA;
    }

    static boolean canToggle(BlockState state, Direction face, boolean sneaking, ItemStack main, ItemStack off) {
        return hasVeneer(state) && panelFace(state, face) != null
                && PrimaryUse.available(state, sneaking, main, off);
    }

    @Override
    public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        Hand hand = Hand.MAIN_HAND;
        if (hand != Hand.MAIN_HAND || !canToggle(state, hit.getSide(), player.isSneaking(),
                player.getMainHandStack(), player.getOffHandStack())) {
            return ActionResult.PASS;
        }
        if (world.isClient) return ActionResult.SUCCESS;
        Direction covered = panelFace(state, hit.getSide());
        BlockPos other = partner(world, pos, state, covered);
        if (player.isSpectator() || !player.canModifyBlocks() || !world.canPlayerModifyAt(player, pos)
                || other != null && !world.canPlayerModifyAt(player, other)) return ActionResult.FAIL;
        boolean next = !inlay(world, pos, state, covered);
        var changed = state.with(INLAY, next);
        if (other != null) {
            var mate = world.getBlockState(other);
            if (inlay(mate) != next) world.setBlockState(other, mate.with(INLAY, next), Block.NOTIFY_ALL);
        }
        // A matching head can have synchronised the foot already.
        if (world.getBlockState(pos) != changed && !world.setBlockState(pos, changed, Block.NOTIFY_ALL)) return ActionResult.FAIL;
        player.sendMessage(Text.translatable(inlay(changed) ? "oikos.inlay.on" : "oikos.inlay.off"), true);
        return ActionResult.CONSUME;
    }
}
