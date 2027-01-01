package com.oliver.oikos;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.ActionResult;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Hand;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.event.GameEvent;

import java.util.ArrayList;

/** ERYDON casements in timber. Only the authored controls are saved. Each style
 * chooses its head, leaves and bottom rail from the local row at mesh time. */
public abstract class WindowBlock extends FurnitureBlock {
    public static final BooleanProperty OPEN = Properties.OPEN;
    public static final EnumProperty<Glass> GLASS = EnumProperty.of("glass", Glass.class);
    public static final EnumProperty<SillSide> SILL_SIDE = EnumProperty.of("sill_side", SillSide.class);
    public static final int FRAME_DEPTH_PIXELS = 4;

    public enum SillSide implements StringIdentifiable {
        OUTWARD("outward"), INWARD("inward"), NONE("none");
        private final String id;
        SillSide(String id) { this.id = id; }
        @Override public String asString() { return id; }
    }

    public enum Glass implements StringIdentifiable {
        NORMAL("normal"), TWO_WAY("two_way"), TWO_WAY_REVERSED("two_way_reversed");
        private final String id;
        Glass(String id) { this.id = id; }
        @Override public String asString() { return id; }
        public boolean isTwoWay() { return this != NORMAL; }

        public boolean mirrorsFace(Direction outside, Direction face, int tintIndex) {
            return tintIndex == 0 && isTwoWay() && face == (this == TWO_WAY_REVERSED ? outside.getOpposite() : outside);
        }
    }

    static final ThreadLocal<BlockPos.Mutable> PROBE = ThreadLocal.withInitial(BlockPos.Mutable::new);
    private static final ThreadLocal<Boolean> SYNCING = new ThreadLocal<>();
    private static final Direction[] SIDES = Direction.values();
    public final String wood, style;

    WindowBlock(Settings settings, String wood, String style) {
        super(settings.nonOpaque().dynamicBounds());
        this.wood = wood;
        this.style = style;
        setDefaultState(getDefaultState().with(FACING, Direction.NORTH).with(OPEN, false)
                .with(GLASS, Glass.NORMAL).with(SILL_SIDE, SillSide.OUTWARD));
    }

    @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, OPEN, SILL_SIDE, GLASS);
    }

    @Override public BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    // Lighting engines must never call into a neighbouring chunk for a dynamic outline.
    @Override public boolean isTransparent(BlockState state, BlockView world, BlockPos pos) {
        return true;
    }

    /** Each turn occupies two wall planes. Connecting through a plane is only
     * possible along its width or height, never through the glass. */
    public static Direction secondaryFacing(BlockState state) {
        if (state.getBlock() instanceof WindowFrenchGeorgianBlock)
            return state.get(WindowFrenchGeorgianBlock.CORNER).secondaryFacing(state.get(FACING));
        return switch (state.get(WindowGothicBlock.JOIN)) {
            case CORNER_LEFT -> state.get(FACING).rotateYCounterclockwise();
            case CORNER_RIGHT -> state.get(FACING).rotateYClockwise();
            default -> null;
        };
    }

    // Chunk render snapshots are safe to read. Live server queries may only
    // inspect already loaded neighbours from the server thread.
    static BlockState read(BlockView view, BlockPos pos) {
        if (view instanceof ServerWorld server && server.getServer() != null) {
            if (!server.getServer().isOnThread()) return Blocks.AIR.getDefaultState();
            var chunk = server.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4);
            return chunk == null ? Blocks.AIR.getDefaultState() : chunk.getBlockState(pos);
        }
        return view.getBlockState(pos);
    }

    static boolean matches(BlockState other, Block block, Direction face) {
        return other.isOf(block) && (other.get(FACING) == face || secondaryFacing(other) == face);
    }

    private static boolean joined(BlockState state, Direction side, BlockState other) {
        Direction primary = state.get(FACING), secondary = secondaryFacing(state);
        return (side.getAxis() != primary.getAxis() && matches(other, state.getBlock(), primary))
                || (secondary != null && side.getAxis() != secondary.getAxis() && matches(other, state.getBlock(), secondary));
    }

    abstract BlockState turn(BlockState state, boolean right);
    abstract BlockState hinged(BlockState state, BlockState source, boolean left);

    @Override public boolean canReplace(BlockState state, ItemPlacementContext ctx) {
        return ctx.getStack().isOf(asItem()) && corner(state, ctx) != null;
    }

    private BlockState corner(BlockState state, ItemPlacementContext ctx) {
        return corner(ctx.getWorld(), ctx.getBlockPos(), state, ctx.getSide(), ctx.getHorizontalPlayerFacing().getOpposite(),
                ctx.canReplaceExisting(), ctx.shouldCancelInteraction());
    }

    BlockState corner(BlockView world, BlockPos pos, BlockState state, Direction side, Direction preferred,
                      boolean direct, boolean sneaking) {
        if (sneaking || secondaryFacing(state) != null || direct && side.getAxis().isVertical()) return null;
        Direction requested = !direct && side.getAxis().isHorizontal() ? side : preferred;
        var face = state.get(FACING);
        if (requested.getAxis() == face.getAxis() || matches(read(world, pos.offset(requested)), this, face)) return null;
        return turn(state, requested == face.rotateYClockwise());
    }

    @Override public BlockState getPlacementState(ItemPlacementContext ctx) {
        var world = ctx.getWorld();
        var pos = ctx.getBlockPos();
        var current = world.getBlockState(pos);
        if (current.isOf(this)) return corner(current, ctx);
        return placement(world, pos, ctx.getSide(), ctx.getHorizontalPlayerFacing().getOpposite(),
                ctx.getHitPos(), world.isReceivingRedstonePower(pos));
    }

    BlockState placement(BlockView world, BlockPos pos, Direction side, Direction preferred, Vec3d hit, boolean powered) {
        var support = read(world, pos.offset(side.getOpposite()));
        var face = side.getAxis().isHorizontal() ? side : preferred;
        Direction layer = layerFace(support);
        if (layer != null && side.getAxis() != layer.getAxis()) face = layer;

        BlockState source = support;
        Direction plane = support.isOf(this) ? connectedFace(support, side, face) : null;
        if (plane == null) {
            for (Direction offset : SIDES) {
                var other = read(world, pos.offset(offset));
                if (!other.isOf(this)) continue;
                Direction candidate = connectedFace(other, offset, face);
                if (candidate != null && candidate.getAxis() == face.getAxis()) {
                    source = other;
                    plane = candidate;
                    break;
                }
            }
        }
        if (plane != null) face = plane;
        var state = getDefaultState().with(FACING, face);
        if (plane != null && secondaryFacing(source) == null) return source;
        state = plane == null ? state.with(OPEN, powered) : controls(state, source);
        return hinged(state, plane == null ? null : source, leftHinge(world, pos, face, hit));
    }

    private static Direction connectedFace(BlockState other, Direction offset, Direction preferred) {
        var main = other.get(FACING);
        var secondary = secondaryFacing(other);
        if (offset.getAxis().isVertical())
            return secondary != null && preferred.getAxis() == secondary.getAxis() ? secondary : main;
        return offset.getAxis() == main.getAxis() ? secondary : main;
    }

    /** Window facing points to the occupied boundary. Panelling stores the opposite, growth direction. */
    static Direction layerFace(BlockState state) {
        if (LayerSupport.depth(state) * 2 != FRAME_DEPTH_PIXELS) return null;
        if (state.getBlock() instanceof PanellingBlock)
            return PanellingBlock.singleWall(state) ? state.get(FACING).getOpposite() : null;
        if (state.getBlock() instanceof WoodLayerBlock layer)
            return layer.kind() == WoodLayerBlock.Kind.VERTICAL ? state.get(FACING) : null;
        var id = Registries.BLOCK.getId(state.getBlock());
        if (!id.getNamespace().equals("erydon")) return null;
        if (id.getPath().endsWith("_layer_vertical") && state.contains(FACING)) return state.get(FACING);
        if (!id.getPath().endsWith("_layer_multiface")) return null;
        Direction only = null;
        for (var side : SIDES) {
            var property = state.getBlock().getStateManager().getProperty(side.asString());
            if (!(property instanceof BooleanProperty face) || !state.get(face)) continue;
            if (only != null || side.getAxis().isVertical()) return null;
            only = side;
        }
        return only;
    }

    private static boolean leftHinge(BlockView world, BlockPos pos, Direction facing, Vec3d hit) {
        Direction right = facing.rotateYClockwise();
        int score = 0;
        for (int i = 0; i < 2; i++) {
            var r = pos.up(i).offset(right);
            var l = pos.up(i).offset(right.getOpposite());
            if (read(world, r).isOpaqueFullCube(world, r)) score++;
            if (read(world, l).isOpaqueFullCube(world, l)) score--;
        }
        if (score != 0) return score > 0;
        double x = hit.x - pos.getX() - .5, z = hit.z - pos.getZ() - .5;
        return x * right.getOffsetX() + z * right.getOffsetZ() < 0;
    }

    @Override public void afterBreak(World world, PlayerEntity player, BlockPos pos, BlockState state,
                                      BlockEntity entity, ItemStack tool) {
        super.afterBreak(world, player, pos, state, entity, tool);
        if (!world.isClient && !player.getAbilities().creativeMode && secondaryFacing(state) != null)
            dropStack(world, pos, new ItemStack(this));
    }

    @Override public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        Hand hand = Hand.MAIN_HAND;
        if (player.isSneaking() || hit.getSide().getAxis().isVertical()
                || !PrimaryUse.available(state, player, hand)) return ActionResult.PASS;
        if (world.isClient) return ActionResult.SUCCESS;
        boolean open = !state.get(OPEN);
        if (player.isSpectator() || !player.canModifyBlocks()
                || !edit(new BookshelfDoorBlock.ServerPanel(world, player, false), pos, state.with(OPEN, open)))
            return ActionResult.FAIL;
        world.playSound(null, pos, open ? SoundEvents.BLOCK_WOODEN_DOOR_OPEN : SoundEvents.BLOCK_WOODEN_DOOR_CLOSE,
                SoundCategory.BLOCKS, 1, 1);
        world.emitGameEvent(player, open ? GameEvent.BLOCK_OPEN : GameEvent.BLOCK_CLOSE, pos);
        return ActionResult.CONSUME;
    }

    private static BlockState controls(BlockState state, BlockState settings) {
        return state.with(OPEN, settings.get(OPEN)).with(GLASS, settings.get(GLASS)).with(SILL_SIDE, settings.get(SILL_SIDE));
    }

    @Override public void onPlaced(World world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.onPlaced(world, pos, state, placer, stack);
        if (world.isClient) return;
        // Most placements already inherit all controls. Walk the run only on a bridge.
        for (var side : SIDES) {
            var other = read(world, pos.offset(side));
            if (joined(state, side, other) && controls(other, state) != other) {
                change(new BookshelfDoorBlock.ServerPanel(world, placer instanceof PlayerEntity p ? p : null, false),
                        pos, state, true, placer instanceof PlayerEntity);
                break;
            }
        }
    }

    @Override public void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState old, boolean notify) {
        super.onBlockAdded(state, world, pos, old, notify);
        if (world.isClient || !old.isOf(this) || SYNCING.get() != null || controls(old, state) == old) return;
        change(new BookshelfDoorBlock.ServerPanel(world, null, true), pos, state, true, false);
    }

    @Override public void neighborUpdate(BlockState state, World world, BlockPos pos, Block block, BlockPos from, boolean notify) {
        // Redstone forces opening. Removing power leaves the manual setting alone.
        if (!world.isClient && !state.get(OPEN) && SYNCING.get() == null && world.isReceivingRedstonePower(pos))
            change(new BookshelfDoorBlock.ServerPanel(world, null, false), pos, state.with(OPEN, true), false, false);
    }

    static boolean edit(BookshelfDoorBlock.PanelAccess world, BlockPos seed, BlockState next) {
        return change(world, seed, next, false, true);
    }

    private record Cell(BlockPos pos, BlockState before) {}
    private record Edit(BlockState settings, int rotation, boolean open, boolean glass, boolean sill) {
        BlockState apply(BlockState state) {
            if (rotation != 0) state = state.with(FACING, Direction.fromHorizontal(state.get(FACING).getHorizontal() + rotation));
            if (open) state = state.with(OPEN, settings.get(OPEN));
            if (glass) state = state.with(GLASS, settings.get(GLASS));
            if (sill) state = state.with(SILL_SIDE, settings.get(SILL_SIDE));
            return state;
        }
    }

    private static boolean change(BookshelfDoorBlock.PanelAccess world, BlockPos seed, BlockState next,
                                  boolean reconcile, boolean checkPermissions) {
        if (!world.inBounds(seed) || !world.loaded(seed) || SYNCING.get() != null) return false;
        var start = world.state(seed);
        if (!(start.getBlock() instanceof WindowBlock) || !next.isOf(start.getBlock())) return false;
        var cells = new ArrayList<Cell>();
        var seen = new LongOpenHashSet();
        cells.add(new Cell(seed.toImmutable(), start));
        seen.add(seed.asLong());
        var probe = new BlockPos.Mutable();
        boolean wide = false;
        for (int i = 0; i < cells.size(); i++) {
            var cell = cells.get(i);
            if (checkPermissions && !world.mayModify(cell.pos)) return false;
            for (var side : SIDES) {
                if (side.getAxis() == cell.before.get(FACING).getAxis() && secondaryFacing(cell.before) == null) continue;
                probe.set(cell.pos, side);
                if (!world.inBounds(probe) || seen.contains(probe.asLong())) continue;
                if (!world.loaded(probe)) return false;
                var other = world.state(probe);
                // A corner rejected on one leg can be reached through its other leg later.
                if (!joined(cell.before, side, other)) continue;
                seen.add(probe.asLong());
                cells.add(new Cell(probe.toImmutable(), other));
                wide |= side.getAxis().isHorizontal();
            }
        }

        // A single column can turn by 90 degrees. A wider assembly must stay in
        // its plane. Preserve the relative orientation of each arm of a return.
        var front = start.get(FACING);
        var target = front == next.get(FACING) ? front : wide ? front.getOpposite() : next.get(FACING);
        int rotation = (target.getHorizontal() - front.getHorizontal()) & 3;
        var edit = new Edit(next, rotation, reconcile || start.get(OPEN) != next.get(OPEN),
                reconcile || start.get(GLASS) != next.get(GLASS), reconcile || start.get(SILL_SIDE) != next.get(SILL_SIDE));
        SYNCING.set(true);
        try {
            for (int i = 0; i < cells.size(); i++) {
                var cell = cells.get(i);
                var state = edit.apply(cell.before);
                if (world.loaded(cell.pos) && world.state(cell.pos) == cell.before
                        && (state == cell.before || world.set(cell.pos, state))) continue;
                // A neighbour callback can replace a cell. Restore only our own writes.
                for (int j = i - 1; j >= 0; j--) {
                    var original = cells.get(j);
                    var written = edit.apply(original.before);
                    if (written != original.before && world.loaded(original.pos) && world.state(original.pos) == written)
                        world.set(original.pos, original.before);
                }
                return false;
            }
            return true;
        } finally {
            SYNCING.remove();
        }
    }

    static int rotation(BlockState state) { return (state.get(FACING).getHorizontal() + 2) & 3; }

    static VoxelShape turn(VoxelShape shape) {
        VoxelShape[] result = {VoxelShapes.empty()};
        shape.forEachBox((x0, y0, z0, x1, y1, z1) -> result[0] = VoxelShapes.union(result[0],
                VoxelShapes.cuboid(1 - z1, y0, x0, 1 - z0, y1, x1)));
        return result[0];
    }
}
