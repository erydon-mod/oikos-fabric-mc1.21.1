package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.MapColor;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.piston.PistonBehavior;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.ActionResult;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Hand;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import net.minecraft.world.WorldEvents;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.Function;

/** The valve and the toilet lid are saved in the block state. Water is decorative. */
public class BathroomBlock extends FurnitureBlock {
    public static final BooleanProperty ON = BooleanProperty.of("on");
    public static final BooleanProperty SECONDARY = BooleanProperty.of("secondary");
    public static final BooleanProperty MIDDLE = BooleanProperty.of("middle");
    public static final BooleanProperty EXTENSION = BooleanProperty.of("extension");
    public static final BooleanProperty OPEN_BACK = BooleanProperty.of("open_back");
    public static final BooleanProperty PEDESTAL = BooleanProperty.of("pedestal");
    public static final BooleanProperty BRONZE = BooleanProperty.of("bronze");
    public static final BooleanProperty LARGE = BooleanProperty.of("large");
    /** Horizontal half-block shifts, as seen from in front of the basin. */
    public enum Offset implements StringIdentifiable {
        CENTRE(0), LEFT(-32), RIGHT(32);
        final int units;
        Offset(int units) { this.units = units; }
        @Override public String asString() { return name().toLowerCase(java.util.Locale.ROOT); }
    }
    public static final EnumProperty<Offset> OFFSET = EnumProperty.of("offset", Offset.class);
    public static int offsetUnits(BlockState state) { return state.get(OFFSET).units; }

    static final List<BooleanProperty> CONTROLS = List.of(ON, BRONZE, PEDESTAL, LARGE);
    public static final int LEFT = 1, RIGHT = 2, FRONT = 4, BACK = 8, COUNTER_DROP = 49;

    public enum Fixture {
        SHOWER("shower_cubicle"), BATH("bath"), SINK("sink"),
        TOILET("toilet"), BIDET("bidet");

        private final String id;

        Fixture(String id) {
            this.id = id;
        }

        private boolean expandable() {
            return this == SHOWER || this == BATH;
        }
    }

    private final String path;
    private final Fixture fixture;

    static BathroomBlock create(String style, Fixture fixture) {
        String path = style + "_" + fixture.id;
        Settings settings = Settings.create().nonOpaque().pistonBehavior(PistonBehavior.DESTROY)
                .mapColor(state -> state.contains(BRONZE) && state.get(BRONZE) ? MapColor.GOLD : MapColor.WHITE)
                .sounds(BlockSoundGroup.CALCITE).strength(1.5f, 6f);
        return switch (fixture) {
            case BATH -> style.equals("georgian") ? new GeorgianBath(settings.dynamicBounds(), path)
                    : new Pair(settings.dynamicBounds(), path, fixture);
            case SHOWER -> new Shower(settings.dynamicBounds(), path);
            case SINK -> new Sink(settings, path);
            default -> new BathroomBlock(settings, path, fixture);
        };
    }

    private BathroomBlock(Settings settings, String path, Fixture fixture) {
        super(settings);
        this.path = path;
        this.fixture = fixture;
        var state = getDefaultState().with(FACING, Direction.NORTH).with(ON, false);
        if (state.contains(SECONDARY)) state = state.with(SECONDARY, false);
        if (state.contains(PEDESTAL)) state = state.with(PEDESTAL, true).with(LARGE, false).with(OFFSET, Offset.CENTRE);
        if (state.contains(BRONZE)) state = state.with(BRONZE, false);
        if (state.contains(MIDDLE)) state = state.with(MIDDLE, false).with(EXTENSION, false).with(OPEN_BACK, false);
        setDefaultState(state);
    }

    public String path() {
        return path;
    }

    public Fixture fixture() {
        return fixture;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, ON);
    }

    // Block builds its state manager before fixture is assigned.
    private static final class Sink extends BathroomBlock {
        Sink(Settings settings, String path) {
            super(settings, path, Fixture.SINK);
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            super.appendProperties(builder);
            builder.add(PEDESTAL, LARGE, OFFSET);
        }
    }

    private static final class Shower extends Pair {
        Shower(Settings settings, String path) {
            super(settings, path, Fixture.SHOWER);
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            super.appendProperties(builder);
            builder.add(MIDDLE, EXTENSION, OPEN_BACK);
        }

        // A section surrounded by taller panels can have no exposed geometry.
        // Keep its top selectable for placing and breaking, with no solid ceiling.
        private static final VoxelShape TARGET = VoxelShapes.cuboid(0, 63 / 64d, 0, 1, 1, 1);

        @Override
        public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            var shape = super.getOutlineShape(state, world, pos, context);
            return shape.isEmpty() && !state.get(MIDDLE) ? TARGET : shape;
        }

        @Override
        public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return super.getOutlineShape(state, world, pos, context);
        }
    }

    private static final class GeorgianBath extends Pair {
        GeorgianBath(Settings settings, String path) {
            super(settings, path, Fixture.BATH);
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            super.appendProperties(builder);
            builder.add(BRONZE);
        }
    }

    public static boolean isPaired(BlockState state) {
        return state.contains(SECONDARY);
    }

    @Override
    public BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, BlockMirror mirror) {
        var mirrored = rotate(state, mirror.getRotation(state.get(FACING)));
        // A reflection swaps viewer-left and viewer-right.
        if (fixture != Fixture.SINK || mirror == BlockMirror.NONE) return mirrored;
        return mirrored.with(OFFSET, switch (state.get(OFFSET)) {
            case LEFT -> Offset.RIGHT;
            case RIGHT -> Offset.LEFT;
            case CENTRE -> Offset.CENTRE;
        });
    }

    /** Local mesh and hitbox connections. Baths widen, showers also join front to back. */
    public static int joins(BlockView world, BlockPos pos, BlockState state) {
        if (world == null || pos == null || state == null || !(state.getBlock() instanceof BathroomBlock block)
                || !block.fixture.expandable()) return 0;
        var front = state.get(FACING);
        var left = front.rotateYClockwise();
        int mask = (connects(state, read(world, pos.offset(left))) ? LEFT : 0)
                | (connects(state, read(world, pos.offset(left.getOpposite()))) ? RIGHT : 0);
        if (block.fixture == Fixture.SHOWER) {
            if (connects(state, read(world, pos.offset(front)))) mask |= FRONT;
            if (state.get(SECONDARY) && state.get(OPEN_BACK)
                    || connects(state, read(world, pos.offset(front.getOpposite())))) mask |= BACK;
        }
        return mask;
    }

    private static BlockState read(BlockView world, BlockPos pos) {
        if (world instanceof World level) {
            if (!level.isInBuildLimit(pos)) return Blocks.AIR.getDefaultState();
            if (level instanceof net.minecraft.server.world.ServerWorld server) {
                // Never wait on a queued chunk load, including during off-thread map renders.
                if (!server.getServer().isOnThread()) return null;
                var chunk = server.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4);
                return chunk == null ? null : chunk.getBlockState(pos);
            }
            if (!level.isChunkLoaded(pos)) return null;
        }
        return world.getBlockState(pos);
    }

    private static boolean connects(BlockState state, BlockState other) {
        return other != null && other.isOf(state.getBlock()) && isPaired(state) && isPaired(other)
                && other.get(FACING) == state.get(FACING)
                && other.get(SECONDARY) == state.get(SECONDARY);
    }

    /** The middle bay owns the tap. For even widths the left middle bay
     * renders it over the seam, with each side owning half the hitbox. */
    public enum BathTap {
        NONE, CENTRE, RIGHT_EDGE, LEFT_EDGE;

        public boolean outlet() { return this == CENTRE || this == RIGHT_EDGE; }

        public static BathTap at(BlockView world, BlockPos pos, BlockState state) {
            if (world == null || pos == null) return CENTRE;
            return locate(p -> read(world, p), pos, state, world instanceof World ? 4096 : 64);
        }

        public static BathTap locate(Function<BlockPos, BlockState> lookup, BlockPos pos, BlockState state, int radius) {
            Direction left = state.get(FACING).rotateYClockwise(), right = left.getOpposite();
            BlockPos.Mutable l = pos.mutableCopy(), r = pos.mutableCopy();
            // Map and model previews can return this very state at every
            // coordinate. Never assume that a run in a BlockView has an end.
            for (int distance = 1; distance <= radius; distance++) {
                boolean a = connects(state, lookup.apply(l.move(left)));
                boolean b = connects(state, lookup.apply(r.move(right)));
                if (a && b) continue;
                if (!a && !b) return CENTRE;
                if (a) return connects(state, lookup.apply(l.move(left))) ? NONE : LEFT_EDGE;
                return connects(state, lookup.apply(r.move(right))) ? NONE : RIGHT_EDGE;
            }
            // Without an edge there is no evidence of a centre.
            return NONE;
        }
    }

    /** Direction to the other cell of a shower or bath. */
    public static Direction partnerSide(BlockState state) {
        Direction front = state.get(FACING);
        Direction axis = switch (((BathroomBlock) state.getBlock()).fixture) {
            case SHOWER -> Direction.UP;
            case BATH -> front.getOpposite();
            default -> throw new IllegalArgumentException("Not a two-block fixture");
        };
        return state.get(SECONDARY) ? axis.getOpposite() : axis;
    }

    private static boolean matches(BlockState state, BlockState other) {
        return connects(state.cycle(SECONDARY), other);
    }

    // No fixture fills a cube. Lighting must never follow a joined bath or shower
    // across a chunk boundary to compute the neighbour-dependent outline.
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
        Profile profile = Profile.FACING_SHAPES[state.get(FACING).getHorizontal()];
        return switch (fixture) {
            case SHOWER -> profile.showers[state.get(MIDDLE) ? 2 : state.get(SECONDARY) ? 1 : 0][joins(world, pos, state)];
            case BATH -> state.get(SECONDARY)
                    ? profile.rear[BathTap.at(world, pos, state).ordinal()][joins(world, pos, state)]
                    : profile.baths[state.contains(BRONZE) ? 1 : 0][joins(world, pos, state)];
            case SINK -> profile.sinks[state.get(LARGE) ? 1 : 0][state.get(OFFSET).ordinal()][state.get(PEDESTAL) ? 1 : 0];
            case TOILET -> profile.toilets[state.get(ON) ? 1 : 0];
            case BIDET -> profile.bidet;
        };
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext context) {
        var world = new Server(context.getWorld(), context.getPlayer());
        var pos = context.getBlockPos();
        var facing = context.getHorizontalPlayerFacing().getOpposite();
        if (fixture == Fixture.SHOWER && context.getSide().getAxis().isHorizontal()) {
            var side = world.state(pos.offset(context.getSide().getOpposite()));
            if (side != null && side.isOf(this) && !side.get(SECONDARY)) facing = side.get(FACING);
        }
        return placement(world, pos, facing);
    }

    BlockState placement(Access world, BlockPos pos, Direction facing) {
        var state = getDefaultState().with(FACING, facing);
        if (state.contains(PEDESTAL)) {
            var below = world.state(pos.down());
            boolean counter = below != null && (below.getBlock() instanceof TableBlock
                    || below.getBlock() instanceof CabinetBlock);
            return state.with(PEDESTAL, !counter);
        }
        if (fixture == Fixture.TOILET && !world.clear(pos, state)) return null;
        if (fixture == Fixture.SHOWER) {
            var changes = ShowerColumn.add(world, pos, state);
            return changes == null ? null : changes.get(0).after();
        }
        if (!fixture.expandable()) return state;
        var extension = extension(world, pos, state);
        return extension == null ? null : extension.state;
    }

    private record Extension(BlockState state, List<Change> changes) {}

    private static boolean joinsAlong(BlockState state, Direction side) {
        return state.get(FACING).getAxis() != side.getAxis();
    }

    // A new bay inherits any water or bronze finish. Only a bridge between
    // differently set neighbours needs to preflight the whole connected group.
    private static Extension extension(Access world, BlockPos pos, BlockState state) {
        boolean wet = false, dry = false, bronze = false, white = false;
        var mateSide = partnerSide(state);
        for (var side : Direction.Type.HORIZONTAL) {
            if (!joinsAlong(state, side)) continue;
            var next = pos.offset(side);
            var adjacent = world.state(next);
            var mate = world.state(next.offset(mateSide));
            if (adjacent == null || mate == null || connects(state, adjacent) != matches(state, mate)) return null;
            if (!connects(state, adjacent)) continue;
            wet |= adjacent.get(ON);
            dry |= !adjacent.get(ON);
            if (state.contains(BRONZE)) {
                bronze |= adjacent.get(BRONZE);
                white |= !adjacent.get(BRONZE);
            }
        }
        state = state.with(ON, wet);
        if (state.contains(BRONZE)) state = state.with(BRONZE, bronze);
        List<Change> changes = wet && dry || bronze && white ? plan(world, pos, state, null) : List.of();
        return changes == null ? null : new Extension(state, changes);
    }

    @Override
    public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        Hand hand = Hand.MAIN_HAND;
        // Matching fittings use placement. PairItem resolves shower ends and the tray.
        if (!PrimaryUse.available(state, player, hand)) return ActionResult.PASS;
        BooleanProperty property = ON;
        if (player.isSneaking()) {
            if (!state.contains(PEDESTAL) || !player.getMainHandStack().isEmpty()
                    || !player.getOffHandStack().isEmpty()) return ActionResult.PASS;
            property = PEDESTAL;
        }
        return operate(world, pos, state, player, property);
    }

    private static ActionResult operate(World world, BlockPos pos, BlockState state, PlayerEntity player,
                                        BooleanProperty property) {
        if (world.isClient) return ActionResult.SUCCESS;
        if (!toggle(world, pos, state, player, property)) return ActionResult.FAIL;
        world.playSound(null, pos, SoundEvents.BLOCK_LEVER_CLICK,
                SoundCategory.BLOCKS, .25f, state.get(property) ? .65f : .8f);
        return ActionResult.CONSUME;
    }

    /** Normal interaction and vanilla debug-stick edits use the same group preflight. */
    public static boolean toggle(World world, BlockPos pos, BlockState state, PlayerEntity player,
                                 BooleanProperty property) {
        if (property == null || player.isSpectator() || !player.canModifyBlocks()) return false;
        return toggle(new Server(world, player), pos, state, property);
    }

    static boolean toggle(Access world, BlockPos pos, BlockState state, BooleanProperty property) {
        return property != null && apply(world, plan(world, pos, state, property));
    }

    static boolean headroom(BlockView world, BlockPos pos, BlockState target) {
        // Like a Daedalon decoration, a basin owns only its anchor. The rim and
        // taps may project into other cells without checking or claiming them.
        if (((BathroomBlock) target.getBlock()).fixture != Fixture.TOILET) return true;
        var up = pos.up();
        if (world instanceof World level && !level.isInBuildLimit(up)) return false;
        var above = read(world, up);
        return above != null && (above.isAir() || !VoxelShapes.matchesAnywhere(
                target.getCollisionShape(world, pos).offset(0, -1, 0), above.getCollisionShape(world, up),
                BooleanBiFunction.AND));
    }

    interface Access {
        BlockState state(BlockPos pos); // null when unloaded
        boolean mayModify(BlockPos pos);
        boolean clear(BlockPos pos, BlockState target);
        boolean set(BlockPos pos, BlockState target);
        boolean stage(BlockPos pos, BlockState target);
        void publish(BlockPos pos, BlockState before);
    }

    private record Server(World world, PlayerEntity player) implements Access {
        public BlockState state(BlockPos pos) { return read(world, pos); }
        public boolean mayModify(BlockPos pos) {
            return world.isInBuildLimit(pos) && world.getWorldBorder().contains(pos) && world.isChunkLoaded(pos)
                    && (player == null || world.canPlayerModifyAt(player, pos));
        }
        public boolean clear(BlockPos pos, BlockState target) {
            return headroom(world, pos, target) && world.canPlace(target, pos, ShapeContext.absent());
        }
        public boolean set(BlockPos pos, BlockState target) {
            return world.setBlockState(pos, target, Block.NOTIFY_ALL);
        }
        // As for BedroomItem, notify neighbours only once all pieces exist.
        public boolean stage(BlockPos pos, BlockState target) {
            return world.setBlockState(pos, target, Block.NOTIFY_LISTENERS | Block.FORCE_STATE | Block.REDRAW_ON_MAIN_THREAD);
        }
        public void publish(BlockPos pos, BlockState before) {
            world.updateNeighbors(pos, before.getBlock());
            before.prepare(world, pos, Block.NOTIFY_LISTENERS);
            world.getBlockState(pos).updateNeighbors(world, pos, Block.NOTIFY_LISTENERS);
        }
    }

    record Change(BlockPos pos, BlockState before, BlockState after) {}

    // Inspect every cell and both ends before writing. A missing chunk could
    // conceal more of the run. For a new bridge (null property), propagate
    // its inherited settings without toggling or touching the new section.
    static List<Change> plan(Access world, BlockPos pos, BlockState state, BooleanProperty property) {
        if (property != null && !state.contains(property)) return null;
        return plan(world, pos, state, property, property == null ? state : state.cycle(property));
    }

    static boolean applyOptions(World world, net.minecraft.server.network.ServerPlayerEntity player, BlockPos pos, BlockState old, BlockState next) {
        if (!isPaired(old) && !old.contains(MIDDLE)) {
            return headroom(world, pos, next) && world.setBlockState(pos, next, Block.NOTIFY_ALL);
        }
        var access = new Server(world, player);
        for (var control : CONTROLS) {
            if (old.contains(control) && old.get(control) != next.get(control))
                return apply(access, plan(access, pos, old, control, next));
        }
        return false;
    }

    private static List<Change> plan(Access world, BlockPos pos, BlockState state, BooleanProperty property, BlockState target) {
        if (property != null && (!CONTROLS.contains(property) || !state.contains(property)
                || world.state(pos) != state)) return null;
        if (state.contains(MIDDLE)) return property == ON ? ShowerColumn.water(world, pos, state) : null;
        var changes = new ArrayList<Change>();
        if (property != null && !checkSection(world, changes, pos, state, target)) return null;
        if (!((BathroomBlock) state.getBlock()).fixture.expandable()) return changes;
        // Only baths reach this step. Their sections join across the width.
        var seen = new HashSet<BlockPos>();
        var pending = new ArrayDeque<BlockPos>();
        seen.add(pos);
        pending.add(pos);
        var mateSide = partnerSide(state);
        while (!pending.isEmpty()) {
            var current = pending.removeFirst();
            for (var side : Direction.Type.HORIZONTAL) {
                if (!joinsAlong(state, side)) continue;
                var next = current.offset(side);
                if (!seen.add(next)) continue;
                var section = world.state(next);
                if (section == null) return null;
                if (!connects(state, section)) {
                    var edge = world.state(next.offset(mateSide));
                    if (edge == null || matches(state, edge)) return null;
                    continue;
                }
                if (!checkSection(world, changes, next, section, target)) return null;
                pending.addLast(next);
            }
        }
        return changes;
    }

    private static boolean checkSection(Access world, List<Change> changes, BlockPos pos, BlockState state,
                                        BlockState target) {
        if (!checkCell(world, changes, pos, state, target)) return false;
        if (!isPaired(state)) return true;
        var other = pos.offset(partnerSide(state));
        var mate = world.state(other);
        return matches(state, mate) && checkCell(world, changes, other, mate, target.cycle(SECONDARY));
    }

    private static boolean checkCell(Access world, List<Change> changes, BlockPos pos, BlockState state,
                                     BlockState target) {
        if (!world.mayModify(pos)) return false;
        if (state != target) changes.add(new Change(pos, state, target));
        return true;
    }

    static boolean apply(Access world, List<Change> changes) {
        if (changes == null) return false;
        if (!changes.isEmpty() && changes.get(0).before().contains(MIDDLE)) {
            return ShowerColumn.commit(world, changes);
        }
        for (int i = 0; i < changes.size(); i++) {
            var c = changes.get(i);
            var now = world.state(c.pos);
            // A normal neighbour update may already have switched the mate.
            if (now == c.after || now == c.before && world.set(c.pos, c.after)) continue;
            for (int j = i - 1; j >= 0; j--) {
                var old = changes.get(j);
                if (world.state(old.pos) == old.after) world.set(old.pos, old.before);
            }
            return false;
        }
        return true;
    }

    BlockItem item(Item.Settings settings) {
        return this instanceof Pair || fixture == Fixture.SINK ? new PairItem(this, settings) : new BlockItem(this, settings);
    }

    static final class PairItem extends BlockItem {
        private PairItem(BathroomBlock block, Item.Settings settings) {
            super(block, settings);
        }

        @Override
        public ActionResult useOnBlock(ItemUsageContext context) {
            var player = context.getPlayer();
            if (((BathroomBlock) getBlock()).fixture == Fixture.SHOWER) {
                var world = new Server(context.getWorld(), player);
                var pos = context.getBlockPos();
                var clicked = world.state(pos);
                var side = context.getSide();
                if (clicked != null && clicked.isOf(getBlock()) && side != Direction.DOWN) {
                    // The tray remains a usable upward target even where the
                    // head is out of reach. Side clicks place a new tray.
                    var anchor = side == Direction.UP ? ShowerColumn.top(world, pos, clicked)
                            : ShowerColumn.floor(world, pos, clicked);
                    if (anchor == null || !world.mayModify(anchor.offset(side))) return ActionResult.FAIL;
                    var next = ItemPlacementContext.offset(new ItemPlacementContext(context), anchor.offset(side), side);
                    return next.canReplaceExisting() ? place(next) : ActionResult.FAIL;
                }
            }
            return super.useOnBlock(context);
        }

        @Override
        protected boolean place(ItemPlacementContext context, BlockState state) {
            // Vanilla would apply these overrides only to the first half after placement.
            var tag = context.getStack().get(net.minecraft.component.DataComponentTypes.BLOCK_STATE);
            if (tag != null) {
                for (var property : state.getProperties()) {
                    String name = property.getName();
                    if (tag.properties().containsKey(name) && !state.get(property).toString().equals(tag.properties().get(name))) return false;
                }
            }
            if (!isPaired(state)) return super.place(context, state);
            var world = context.getWorld();
            return assemble(new Server(world, context.getPlayer()), context.getBlockPos(), state, !world.isClient);
        }
    }

    // A failed placement must leave no half fixture and must not consume the item.
    static boolean assemble(Access world, BlockPos pos, BlockState state, boolean propagate) {
        if (state.contains(MIDDLE)) {
            var changes = ShowerColumn.add(world, pos, state);
            return changes != null && changes.get(0).after() == state && ShowerColumn.commit(world, changes);
        }
        if (!isPaired(state) || state.get(SECONDARY)) return false;
        var other = pos.offset(partnerSide(state));
        var first = world.state(pos);
        var second = world.state(other);
        if (first == null || second == null || !world.mayModify(pos) || !world.mayModify(other)) return false;
        List<Change> changes = List.of();
        if (propagate && ((BathroomBlock) state.getBlock()).fixture.expandable()) {
            var extension = extension(world, pos, state);
            if (extension == null || extension.state != state) return false;
            changes = extension.changes;
        }
        return writePair(world, new Change(pos, first, state),
                new Change(other, second, state.cycle(SECONDARY)), changes);
    }

    private static boolean writePair(Access world, Change a, Change b, List<Change> changes) {
        if (world.state(a.pos) != a.before || !world.stage(a.pos, a.after)) return false;
        boolean placed = world.state(b.pos) == b.before && world.stage(b.pos, b.after);
        if (!placed || world.state(a.pos) != a.after || world.state(b.pos) != b.after || !apply(world, changes)) {
            if (placed && world.state(b.pos) == b.after) world.stage(b.pos, b.before);
            if (world.state(a.pos) == a.after) world.stage(a.pos, a.before);
            return false;
        }
        world.publish(a.pos, a.before);
        world.publish(b.pos, b.before);
        return true;
    }

    private static class Pair extends BathroomBlock {
        Pair(Settings settings, String path, Fixture fixture) {
            super(settings, path, fixture);
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            super.appendProperties(builder);
            builder.add(SECONDARY);
        }

        @Override
        public BlockState getPlacementState(ItemPlacementContext context) {
            BlockState primary = super.getPlacementState(context);
            if (primary == null || !isPaired(primary) || primary.get(SECONDARY)) return primary;
            World world = context.getWorld();
            BlockPos other = context.getBlockPos().offset(partnerSide(primary));
            return world.isChunkLoaded(other) && BedroomItem.canExtend(context, other, primary.cycle(SECONDARY))
                    ? primary : null;
        }

        @Override
        public BlockState getStateForNeighborUpdate(BlockState state, Direction side, BlockState neighbor,
                                                    WorldAccess world, BlockPos pos, BlockPos neighborPos) {
            if (state.contains(MIDDLE)) return ShowerColumn.neighbour(state, side, neighbor);
            if (!isPaired(state)) return state.with(SECONDARY, false);
            if (side != partnerSide(state)) return state;
            return matches(state, neighbor) ? neighbor.cycle(SECONDARY) : Blocks.AIR.getDefaultState();
        }

        @Override
        public void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState oldState, boolean notify) {
            // A shower can have several layers. Never mirror its structural flags onto another layer.
            if (state.contains(MIDDLE)) return;
            // External tools can skip normal neighbour updates. Mirror the valve
            // but avoid detaching a half from an existing partner.
            if (world.isClient || !oldState.isOf(this) || !isPaired(oldState) || !isPaired(state)) return;
            BlockPos other = pos.offset(partnerSide(oldState));
            if (!world.isChunkLoaded(other)) return;
            BlockState mate = world.getBlockState(other);
            if (!matches(oldState, mate)) return;
            int flags = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
            if (partnerSide(state) != partnerSide(oldState)) {
                if (!matches(state, read(world, pos.offset(partnerSide(state))))) {
                    world.setBlockState(pos, oldState, flags);
                }
            } else if (mate != state.cycle(SECONDARY)) {
                world.setBlockState(other, state.cycle(SECONDARY), flags);
            }
        }

        @Override
        public BlockState onBreak(World world, BlockPos pos, BlockState state, PlayerEntity player) {
            if (!world.isClient && player.isCreative() && state.contains(MIDDLE)) {
                ShowerColumn.creativeBreak(new Server(world, player), pos, state);
            } else if (!world.isClient && player.isCreative() && isPaired(state) && state.get(SECONDARY)) {
                // Prevent the other half of a bath dropping in creative.
                BlockPos other = pos.offset(partnerSide(state));
                BlockState primary = world.getBlockState(other);
                if (matches(state, primary)) {
                    world.setBlockState(other, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL | Block.SKIP_DROPS);
                    world.syncWorldEvent(player, WorldEvents.BLOCK_BROKEN, other, Block.getRawIdFromState(primary));
                }
            }
            return super.onBreak(world, pos, state, player);
        }
    }

    /** The same north-facing profile is rotated once and shared across the three styles. */
    private static final class Profile {
        static final Profile[] FACING_SHAPES = new Profile[4];
        static {
            for (var front : Direction.Type.HORIZONTAL) FACING_SHAPES[front.getHorizontal()] = new Profile(front);
        }

        private final Direction front;
        private final VoxelShape[][] showers = new VoxelShape[3][16];
        private final VoxelShape[][] baths = new VoxelShape[2][4];
        private final VoxelShape[][] rear = new VoxelShape[BathTap.values().length][4];
        private final VoxelShape[][][] sinks = new VoxelShape[2][Offset.values().length][2];
        private final VoxelShape[] toilets = new VoxelShape[2];
        private final VoxelShape bidet;

        Profile(Direction front) {
            this.front = front;
            for (int mask = 0; mask < 16; mask++) {
                showers[0][mask] = shower(false, false, mask);
                showers[1][mask] = shower(true, false, mask);
                showers[2][mask] = shower(true, true, mask);
            }
            for (int mask = 0; mask < 4; mask++) {
                baths[0][mask] = bath(false, false, mask);
                baths[1][mask] = bath(false, true, mask);
                var shell = bath(true, false, mask);
                for (var tap : BathTap.values()) {
                    int x = tap == BathTap.RIGHT_EDGE ? 64 : tap == BathTap.LEFT_EDGE ? 0 : 32;
                    rear[tap.ordinal()][mask] = tap == BathTap.NONE ? shell : VoxelShapes.union(shell,
                            box(Math.max(0, x - 12), 38, 51, Math.min(64, x + 12), 45, 62),
                            box(Math.max(0, x - 3), 44, 42, Math.min(64, x + 3), 52, 61));
                }
            }
            for (int i = 0; i < 2; i++) {
                for (var offset : Offset.values()) {
                    sinks[0][offset.ordinal()][i] = sink(32 + offset.units, 28, 9, i == 1);
                    sinks[1][offset.ordinal()][i] = sink(32 + offset.units, 48, 14, i == 1);
                }
                toilets[i] = toilet(i == 1);
            }
            bidet = bidet();
        }

        // The model runs left to right as seen by the player. Looking south
        // at a north-facing fixture, this means decreasing world X.
        VoxelShape box(double left, double y, double z, double right, double y2, double z2) {
            double x = 1 - right / 64;
            double x2 = 1 - left / 64;
            y /= 64;
            z /= 64;
            y2 /= 64;
            z2 /= 64;
            return switch (front) {
                case NORTH -> VoxelShapes.cuboid(x, y, z, x2, y2, z2);
                case EAST -> VoxelShapes.cuboid(1 - z2, y, x, 1 - z, y2, x2);
                case SOUTH -> VoxelShapes.cuboid(1 - x2, y, 1 - z2, 1 - x, y2, 1 - z);
                case WEST -> VoxelShapes.cuboid(z, y, 1 - x2, z2, y2, 1 - x);
                default -> throw new IllegalArgumentException("Fixtures face horizontally");
            };
        }

        VoxelShape shower(boolean upper, boolean middle, int mask) {
            boolean rear = (mask & BACK) == 0;
            int end = rear ? 61 : 64;
            var walls = rear ? box(0, 0, 61, 64, 64, 64) : VoxelShapes.empty();
            if ((mask & LEFT) == 0) walls = VoxelShapes.union(walls, box(0, 0, 0, 3, 64, end));
            if ((mask & RIGHT) == 0) walls = VoxelShapes.union(walls, box(61, 0, 0, 64, 64, end));
            if (middle) return rear ? VoxelShapes.union(walls, box(30, 0, 55, 34, 64, 61)) : walls;
            if (upper) {
                return rear ? VoxelShapes.union(walls, box(21, 57, 19, 43, 60, 41),
                        box(30, 0, 55, 34, 63, 61), box(30, 59, 30, 34, 63, 55)) : walls;
            }
            var tray = VoxelShapes.union(walls, box(0, 0, 0, 64, 4, end));
            if ((mask & FRONT) == 0) tray = VoxelShapes.union(tray, box(0, 4, 0, 64, 5, 4));
            return rear ? VoxelShapes.union(tray, box(21, 59, 52, 43, 67, 61)) : tray;
        }

        VoxelShape bath(boolean back, boolean rolled, int mask) {
            boolean left = (mask & LEFT) == 0, right = (mask & RIGHT) == 0;
            int x = left ? 2 : 0, endX = right ? 62 : 64;
            int z = back ? 0 : 2, endZ = back ? 62 : 64;
            var shell = VoxelShapes.union(box(x, 0, z, endX, 11, endZ),
                    back ? box(x, 11, 56, endX, 38, 62) : box(x, 11, 2, endX, rolled ? 41 : 38, 8));
            if (back) shell = VoxelShapes.union(shell, box(x, 34, 53, endX, 38, 56));
            if (left) shell = VoxelShapes.union(shell, box(2, 11, z, 8, 38, endZ));
            if (right) shell = VoxelShapes.union(shell, box(56, 11, z, 62, 38, endZ));
            if (rolled && left) shell = VoxelShapes.union(shell, box(2, 38, 8, 8, 41, 13));
            if (rolled && right) shell = VoxelShapes.union(shell, box(56, 38, 8, 62, 41, 13));
            return shell;
        }

        VoxelShape sink(int center, int width, int base, boolean pedestal) {
            int drop = pedestal ? 0 : COUNTER_DROP;
            int handles = width == 48 ? 18 : 14;
            var basin = VoxelShapes.union(box(center - width, 49 - drop, 15, center + width, 64 - drop, 61),
                    box(center - handles, 64 - drop, 51, center + handles, 70 - drop, 59),
                    box(center - 3, 70 - drop, 34, center + 3, 76 - drop, 58));
            return pedestal ? VoxelShapes.union(basin, box(center - base, 0, 30, center + base, 49, 48)) : basin;
        }

        VoxelShape bowl(int rise) {
            return VoxelShapes.union(box(21, 0, 18, 43, 15 + rise, 60), box(15, 15 + rise, 6, 49, 29 + rise, 61));
        }

        VoxelShape toilet(boolean open) {
            var lid = open ? box(16, 52, 41, 48, 86, 45) : box(16, 52, 6, 48, 55, 45);
            return VoxelShapes.union(bowl(23), box(14, 52, 46, 50, 85.15, 61),
                    box(29, 85.15, 50, 35, 86, 56), lid);
        }

        VoxelShape bidet() {
            return VoxelShapes.union(bowl(23), box(21, 52, 49, 43, 58, 56), box(29, 58, 28, 35, 64, 55));
        }
    }
}
