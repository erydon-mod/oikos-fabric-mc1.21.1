package com.oliver.oikos;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.Waterloggable;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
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
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.EmptyBlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;

import java.util.Locale;

/** Each railing owns one upright and the near half of each adjoining span. */
public final class RailingBlock extends Block implements Waterloggable {
    public enum Spacing implements StringIdentifiable {
        EVERY_2(2), EVERY_3(3), EVERY_4(4), EVERY_5(5), JOINTS_ONLY(0), NONE(0);

        final int interval;

        Spacing(int interval) { this.interval = interval; }
        @Override public String asString() { return name().toLowerCase(Locale.ROOT); }
    }

    // A stacked rail needs the walking surface even when it lies many cells
    // below the render section. Only the support profile propagates upwards.
    public enum Profile implements StringIdentifiable {
        FLAT(0, null), HALF(4, null),
        STEEP_NORTH(4, Direction.NORTH), STEEP_EAST(4, Direction.EAST),
        STEEP_SOUTH(4, Direction.SOUTH), STEEP_WEST(4, Direction.WEST),
        LOWER_NORTH(6, Direction.NORTH), LOWER_EAST(6, Direction.EAST),
        LOWER_SOUTH(6, Direction.SOUTH), LOWER_WEST(6, Direction.WEST),
        UPPER_NORTH(2, Direction.NORTH), UPPER_EAST(2, Direction.EAST),
        UPPER_SOUTH(2, Direction.SOUTH), UPPER_WEST(2, Direction.WEST),
        FLAT_ODD(0, null), HALF_ODD(4, null),
        LAYER_1(7, null), LAYER_2(6, null), LAYER_3(5, null),
        LAYER_5(3, null), LAYER_6(2, null), LAYER_7(1, null),
        LAYER_1_ODD(7, null), LAYER_2_ODD(6, null), LAYER_3_ODD(5, null),
        LAYER_5_ODD(3, null), LAYER_6_ODD(2, null), LAYER_7_ODD(1, null);

        static final Profile[] ALL = values();
        private static final Profile[] LAYERS = {LAYER_1,LAYER_2,LAYER_3,HALF,LAYER_5,LAYER_6,LAYER_7,FLAT};
        private static final Profile[] ODD = {LAYER_1_ODD,LAYER_2_ODD,LAYER_3_ODD,HALF_ODD,
                LAYER_5_ODD,LAYER_6_ODD,LAYER_7_ODD,FLAT_ODD};
        final int drop;
        final Direction uphill;

        Profile(int drop, Direction uphill) {
            this.drop = drop;
            this.uphill = uphill;
        }

        public Direction uphill() { return uphill; }

        // A layer gives no uphill direction. Match alternating tiers so a
        // tall stack crossing a block boundary cannot connect to the wrong row.
        Profile stacked() {
            return uphill == null ? (odd() ? LAYERS : ODD)[7-drop] : this;
        }

        boolean odd() { return uphill == null && ODD[7-drop] == this; }

        static Profile slope(int drop, Direction uphill) {
            int start = drop == 4 ? 2 : drop == 6 ? 6 : 10;
            return ALL[start + (uphill.getHorizontal() ^ 2)];
        }

        int riseToEdge(Direction direction) {
            if (uphill == null || uphill.getAxis() != direction.getAxis()) return 0;
            return (drop == 4 ? 4 : 2) * (direction == uphill ? 1 : -1);
        }

        @Override public String asString() { return name().toLowerCase(Locale.ROOT); }
    }

    public static final EnumProperty<Spacing> SPACING = EnumProperty.of("spacing", Spacing.class);
    public static final EnumProperty<Profile> PROFILE = EnumProperty.of("profile", Profile.class);
    public static final BooleanProperty WATERLOGGED = Properties.WATERLOGGED;

    // Clockwise groups of four starting north, north-east, north-north-east
    // and north-north-west. Opposites always differ by bit 1.
    private static final int[] DX = {0,1,0,-1, 1,1,-1,-1, 1,2,-1,-2, -1,2,1,-2};
    private static final int[] DZ = {-1,0,1,0, -1,1,1,-1, -2,1,2,-1, -2,-1,2,1};

    public static int dx(int arm) { return DX[arm]; }
    public static int dz(int arm) { return DZ[arm]; }

    // Signed bytes keep +8 and -8 distinct on full-height stair runs.
    static int grade(long slopes, long obliques, int arm) {
        return (byte) ((arm < 8 ? slopes : obliques) >> (8*(arm & 7)));
    }

    /** Heights are in eighths of a block. Rise describes the entire span,
     * so each arm rises half that distance before meeting its counterpart. */
    public record Layout(int arms, long slopes, int base, boolean top, boolean bottom, boolean pier,
                         int above, int below, int columns, long obliques, int extensions) {
        public Layout(int arms, long slopes, int base, boolean top, boolean bottom, boolean pier) {
            this(arms, slopes, base, top, bottom, pier, 0, 0, 0, 0, 0);
        }

        public int rise(int arm) {
            return grade(slopes, obliques, arm);
        }

        /** Extra sixteenths past the Georgian wall's standard five-pixel reach. */
        public int extension(int arm) { return (extensions >>> (2*arm)) & 3; }
    }

    public static final Layout ICON = new Layout(10, 0, 0, true, true, true);
    private final String material, style;

    public RailingBlock(Settings settings, String material, String style) {
        super(settings.nonOpaque().dynamicBounds());
        this.material = material;
        this.style = style;
        setDefaultState(getDefaultState().with(SPACING, Spacing.EVERY_4)
                .with(PROFILE, Profile.FLAT).with(WATERLOGGED, false));
    }

    public boolean timber() { return style.equals("wall"); }
    public String material() { return material; }
    public String metal() { return material; }
    public String style() { return style; }
    public String path() { return material + (timber() ? "_georgian_wall" : "_" + style + "_railing"); }

    @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(SPACING, PROFILE, WATERLOGGED);
    }

    @Override public BlockState rotate(BlockState state, BlockRotation rotation) {
        var p = state.get(PROFILE);
        return p.uphill == null ? state : state.with(PROFILE, Profile.slope(p.drop, rotation.rotate(p.uphill)));
    }

    @Override public BlockState mirror(BlockState state, BlockMirror mirror) {
        var p = state.get(PROFILE);
        return p.uphill == null ? state : state.with(PROFILE, Profile.slope(p.drop, mirror.apply(p.uphill)));
    }

    static Profile support(BlockState state) {
        if (state.getBlock() instanceof RailingBlock) return state.get(PROFILE).stacked();
        if (state.isAir()) return Profile.FLAT;
        if (state.contains(Properties.SLAB_TYPE) && state.get(Properties.SLAB_TYPE) != SlabType.BOTTOM)
            return Profile.FLAT;
        int depth = LayerSupport.depth(state);
        if (depth != 0) {
            // ERYDON uses equal 1..8 and top properties, plus a multiface
            // veneer. Only an isolated floor face is a horizontal support.
            Boolean top = LayerSupport.top(state);
            if (top != null) {
                return top ? Profile.FLAT : Profile.LAYERS[depth-1];
            }
            if (state.contains(Properties.DOWN) && state.contains(Properties.UP)) {
                if (!state.get(Properties.DOWN)) return Profile.FLAT;
                for (var direction : Direction.values()) {
                    if (direction == Direction.DOWN) continue;
                    var face = net.minecraft.block.ConnectingBlock.FACING_PROPERTIES.get(direction);
                    if (!state.contains(face) || state.get(face)) return Profile.FLAT;
                }
                return Profile.LAYERS[depth-1];
            }
        }
        var properties = state.getBlock().getStateManager();
        // Lawn and terrain layers may have a facing but no top flag. Some
        // Conquest slabs also store a layer count alongside vanilla slab type.
        // Resolve them before ordinary slabs and before looking at facing.
        if (properties.getProperty("layers") != null || properties.getProperty("layer") != null
                || properties.getProperty("height") instanceof IntProperty || properties.getProperty("thickness") instanceof IntProperty
                || Registries.BLOCK.getId(state.getBlock()).getPath().contains("_layer")) {
            return layerSeat(state);
        }
        // Other mods can give an eight-step floor its own property name.
        // Require a full-width, flat outline before treating it as a layer.
        for (var field : state.getProperties()) {
            if (field instanceof IntProperty variable && variable.getValues().size() == 8
                    && variable.getValues().contains(1)) return layerSeat(state);
        }
        if (state.contains(Properties.SLAB_TYPE)) return Profile.HALF;
        if (!state.contains(Properties.HORIZONTAL_FACING)) return Profile.FLAT;
        var front = state.get(Properties.HORIZONTAL_FACING);
        if (state.getBlock() instanceof ShallowStairsBlock stair) {
            return Profile.slope(stair.upper() ? 2 : 6, front);
        }
        var id = Registries.BLOCK.getId(state.getBlock());
        // ERYDON is optional. Its solid ramps face downhill, unlike its
        // framed glazing and stairs. The two shallow stair IDs own the half.
        if (id.getNamespace().equals("erydon")) {
            String path = id.getPath();
            if (path.endsWith("_stairs_shallow_top")) return Profile.slope(2, front);
            if (path.endsWith("_stairs_shallow_bottom")) return Profile.slope(6, front);
            if (path.startsWith("glazing_")) {
                if (path.endsWith("_shallow_slope_lower")) return Profile.slope(6, front);
                if (path.endsWith("_shallow_slope_upper")) return Profile.slope(2, front);
                if (path.endsWith("_slope")) return Profile.slope(4, front);
            }
            if (state.contains(Properties.BLOCK_HALF) && state.get(Properties.BLOCK_HALF) == BlockHalf.TOP) {
                return Profile.FLAT;
            }
            if (path.endsWith("_slope_shallow_lower")) return Profile.slope(6, front.getOpposite());
            if (path.endsWith("_slope_shallow_upper")) return Profile.slope(2, front.getOpposite());
            if (path.endsWith("_slope")) return Profile.slope(4, front.getOpposite());
        }
        return state.getBlock() instanceof StairsBlock && state.get(Properties.BLOCK_HALF) == BlockHalf.BOTTOM
                ? Profile.slope(4, front) : Profile.FLAT;
    }

    // Only called for placement and support changes. A state-only outline
    // keeps snow's visible height and handles nonuniform steps (1,2,4,6)
    // without asking a chunk for neighbours. Reject upright boards, narrow
    // pillars, corner slabs and top-mounted covers even if named "layer".
    private static Profile layerSeat(BlockState state) {
        var shape = state.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
        if (shape.isEmpty()) return Profile.FLAT;
        var box = shape.getBoundingBox();
        if (box.minX != 0 || box.minY != 0 || box.minZ != 0 || box.maxX != 1 || box.maxZ != 1)
            return Profile.FLAT;
        if (box.maxY >= 1 || VoxelShapes.matchesAnywhere(VoxelShapes.cuboid(box), shape,
                BooleanBiFunction.ONLY_FIRST)) return Profile.FLAT;
        int eighths = Math.max(1, Math.min(8, (int)Math.round(box.maxY * 8)));
        return Profile.LAYERS[eighths-1];
    }

    public static BlockState supported(BlockState state, BlockState below) {
        var seat = support(below);
        // The authored timber walls have flat, slab and inclined components.
        if (seat.uphill == null && seat.drop % 4 != 0 && ((RailingBlock) state.getBlock()).timber()) {
            seat = seat.odd() ? Profile.FLAT_ODD : Profile.FLAT;
        }
        return state.with(PROFILE, seat);
    }

    @Override public BlockState getPlacementState(ItemPlacementContext context) {
        var world = context.getWorld();
        var pos = context.getBlockPos();
        var state = supported(getDefaultState(), world.getBlockState(pos.down()))
                .with(WATERLOGGED, world.getFluidState(pos).getFluid() == Fluids.WATER);
        var clicked = world.getBlockState(pos.offset(context.getSide().getOpposite()));
        return state.with(SPACING, clicked.getBlock() instanceof RailingBlock rail
                && (rail.style.equals(style) || !context.getSide().getAxis().isHorizontal()) ? clicked.get(SPACING)
                : new RailingConnections(world).inherit(pos, state));
    }

    @Override public FluidState getFluidState(BlockState state) {
        return state.get(WATERLOGGED) ? Fluids.WATER.getStill(false) : super.getFluidState(state);
    }

    @Override public BlockState getStateForNeighborUpdate(BlockState state, Direction side, BlockState neighbour,
                                                          WorldAccess world, BlockPos pos, BlockPos other) {
        if (state.get(WATERLOGGED)) world.scheduleFluidTick(pos, Fluids.WATER, Fluids.WATER.getTickRate(world));
        return side == Direction.DOWN ? supported(state, neighbour) : state;
    }

    @Override public void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState old, boolean notify) {
        if (world.isClient || old.isOf(this)) return;
        // Commands and builder tools may place a default state directly.
        var seated = supported(state, world.getBlockState(pos.down()));
        if (seated != state) world.setBlockState(pos, seated, NOTIFY_ALL);
    }

    static boolean editSpacing(BookshelfDoorBlock.PanelAccess world, BlockPos seed, Spacing next) {
        return new RailingConnections(world).edit(seed, next);
    }

    @Override public ActionResult onUse(BlockState state, World world, BlockPos pos,
                                        PlayerEntity player, BlockHitResult hit) {
        Hand hand = Hand.MAIN_HAND;
        if (!player.canModifyBlocks() || player.isSneaking() || !hit.getSide().getAxis().isHorizontal()
                || !PrimaryUse.available(state, player, hand)) return ActionResult.PASS;
        if (world.isClient) return ActionResult.SUCCESS;
        var next = state.cycle(SPACING).get(SPACING);
        boolean changed = editSpacing(new BookshelfDoorBlock.ServerPanel(world, player, true), pos, next);
        player.sendMessage(changed ? Text.translatable("message.oikos.railing.spacing",
                        Text.translatable("message.oikos.railing." + next.asString()))
                : Text.translatable("message.oikos.railing.failed"), true);
        return ActionResult.CONSUME;
    }

    public static Layout layout(BlockView world, BlockPos pos, BlockState state) {
        if (state == null) return ICON;
        if (world == null || pos == null || world == EmptyBlockView.INSTANCE
                || world instanceof ServerWorld server && !server.getServer().isOnThread()) {
            return new Layout(0, 0, -state.get(PROFILE).drop, true, true, state.get(SPACING) != Spacing.NONE);
        }
        return new RailingConnections(world).layout(pos, state);
    }

    // Starlight samples faces on chunk workers. Never enter the route resolver here.
    @Override public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        return VoxelShapes.empty();
    }

    @Override public boolean isTransparent(BlockState state, BlockView world, BlockPos pos) {
        return !state.get(WATERLOGGED);
    }

    @Override public int getOpacity(BlockState state, BlockView world, BlockPos pos) {
        return state.get(WATERLOGGED) ? 1 : 0;
    }

    // Share the same interaction shapes between finishes. The cap and plinth
    // artwork changes on stacking, but not the usable width of a span.
    private static final Cache<Shape, VoxelShape> SHAPES = CacheBuilder.newBuilder().maximumSize(512).build();
    private record Shape(int arms, long slopes, long obliques, int base, boolean pier, int columns, int extensions, boolean timber) {
        private static final int MAX_BOXES = 50;
        private static final int[] STRIDES = {1, 2, 3, 4, 5, 10};

        VoxelShape build() {
            // Count merged boxes only on cache misses. A busy junction can
            // split into many more boxes than the slices used to build it.
            for (int stride : STRIDES) {
                var shape = build(stride, 0, 1, false);
                if (shape.getBoundingBoxes().size() <= MAX_BOXES) return shape;
            }
            // A mix of different grades can fragment even one slice per arm.
            // Keep that horizontal footprint and its full vertical extent.
            // All rectangles touch the centre, giving one contiguous interval
            // per horizontal strip (at most 33 strips for 16 arms and a post).
            int low = 0, high = 0;
            for (int bits = arms; bits != 0; bits &= bits - 1) {
                int rise = grade(slopes, obliques, Integer.numberOfTrailingZeros(bits));
                low = Math.min(low, rise);
                high = Math.max(high, rise);
            }
            return build(10, low / 16., 1 + high / 16., true);
        }

        private VoxelShape build(int stride, double minY, double maxY, boolean flat) {
            double radius = (timber ? pier ? 5.86867 : 4 : pier ? 1.75 : .75)/16;
            double width = (timber ? 3.25 : .875)/16;
            var result = VoxelShapes.cuboid(.5-radius, minY, .5-radius, .5+radius, maxY, .5+radius);
            for (int bits = arms; bits != 0; bits &= bits - 1) {
                int arm = Integer.numberOfTrailingZeros(bits);
                int rise = grade(slopes, obliques, arm);
                int steps = arm >= 8 ? 10 : arm >= 4 ? 6 : rise == 0 ? 1 : 4;
                double length = (columns & 1 << arm) != 0 ? .5 + (5 + ((extensions >>> (2*arm)) & 3))/16. : .5;
                double x = dx(arm) * length / steps, z = dz(arm) * length / steps;
                double y = rise / (16.0 * steps);
                double rx = arm >= 4 || x == 0 ? width : 0;
                double rz = arm >= 4 || z == 0 ? width : 0;
                // Merge adjacent slices along each arm without moving either
                // endpoint, the central post or the seat of the junction.
                for (int i = 0; i < steps; i += stride) {
                    int last = Math.min(i + stride, steps) - 1;
                    double x0 = .5 + i*x, x1 = .5 + last*x + x;
                    double z0 = .5 + i*z, z1 = .5 + last*z + z;
                    double bottom = flat ? minY : (y < 0 ? last : i)*y + Math.min(0,y);
                    double top = flat ? maxY : 1 + (y < 0 ? i : last)*y + Math.max(0,y);
                    var slice = VoxelShapes.cuboid(Math.min(x0, x1)-rx, bottom, Math.min(z0, z1)-rz,
                            Math.max(x0, x1)+rx, top, Math.max(z0, z1)+rz);
                    result = VoxelShapes.combine(result, slice, BooleanBiFunction.OR);
                }
            }
            return result.simplify().offset(0, base/8., 0);
        }
    }

    @Override public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        var l = layout(world, pos, state);
        var key = new Shape(l.arms, l.slopes, l.obliques, l.base, l.pier, l.columns, l.extensions, timber());
        return SHAPES.asMap().computeIfAbsent(key, Shape::build);
    }
}
