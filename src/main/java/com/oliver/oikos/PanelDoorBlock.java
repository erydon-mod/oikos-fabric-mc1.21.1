package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.ai.pathing.NavigationType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.util.ActionResult;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Hand;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;

import static com.oliver.oikos.BookshelfDoorBlock.*;

/** A two-sided panel door. The leaf and casing share the same origin in 64ths. */
public final class PanelDoorBlock extends FurnitureBlock {
    public enum Mount implements StringIdentifiable {
        // The owner sits outside the arch. ARCH aligns the front of the
        // timber with the jamb. REVEAL also tucks the projecting grip inside.
        CENTRE(32), FRONT(8), BACK(56), ARCH(68), REVEAL(73), ARCH_CENTRE(96);
        public final int depth;
        Mount(int depth) { this.depth = depth; }
        public boolean recessed() { return depth > 64; }
        public String asString() { return name().toLowerCase(java.util.Locale.ROOT); }
    }

    public static final EnumProperty<Mount> OFFSET = EnumProperty.of("offset", Mount.class);
    // Derived by the server after a structural edit. Keep the player's chosen
    // mount separately, so an incomplete arch can revert without losing it.
    // Keep the two original NBT values. The third records the projecting
    // Georgian face even where a wide arch has air behind the door.
    public enum Fit implements StringIdentifiable {
        NONE("false"), STANDARD("true"), GEORGIAN("georgian");
        private final String id;
        Fit(String id) { this.id = id; }
        public String asString() { return id; }
    }
    public static final EnumProperty<Fit> FITTED = EnumProperty.of("fitted", Fit.class);

    public static boolean fitted(BlockState state) { return state.get(FITTED) != Fit.NONE; }

    public static final int RIM = 4, THICKNESS = 8;
    // Georgian plinths and crowns project four units beyond the block face.
    public static final int GEORGIAN_DEPTH = Mount.ARCH.depth - 4;
    // A single Georgian arch has two 9/64 shafts. Keep the hinge at 4/64
    // so the open leaf folds clear of the player's 0.6-block passage.
    public static int leafEdge(int depth, int mask, int rim) {
        return depth == GEORGIAN_DEPTH && (mask & (LEFT | RIGHT)) == (LEFT | RIGHT) ? 9 : rim;
    }
    private static final int GEORGIAN_SLOT = Mount.values().length;
    private static final VoxelShape[][][] SHAPES = new VoxelShape[4][GEORGIAN_SLOT + 1][];
    private static final java.util.concurrent.ConcurrentMap<Integer, VoxelShape[]> RECESSED =
            new java.util.concurrent.ConcurrentHashMap<>();

    static {
        for (var face : Direction.Type.HORIZONTAL) {
            var rows = SHAPES[face.getHorizontal()];
            for (var offset : Mount.values()) rows[offset.ordinal()] = frames(face, offset.depth, RIM);
            rows[GEORGIAN_SLOT] = frames(face, GEORGIAN_DEPTH, RIM);
        }
    }

    private static VoxelShape[] frames(Direction face, int depth, int rim) {
        var row = new VoxelShape[17];
        int z = depth - THICKNESS / 2;
        row[16] = box(face, 0, 64, 0, 64, z, z + THICKNESS);
        var left = box(face, 0, rim, 0, 64, z, z + THICKNESS);
        var right = box(face, 64 - rim, 64, 0, 64, z, z + THICKNESS);
        var lintel = box(face, 0, 64, 64 - RIM, 64, z, z + THICKNESS);
        for (int mask = 0; mask < 16; mask++) {
            var shape = VoxelShapes.empty();
            if ((mask & TOP) != 0) shape = lintel;
            int edge = leafEdge(depth, mask, rim);
            if ((mask & LEFT) != 0) shape = VoxelShapes.union(shape, edge == rim ? left :
                    box(face, 0, edge, 0, 64, z, z + THICKNESS));
            if ((mask & RIGHT) != 0) shape = VoxelShapes.union(shape, edge == rim ? right :
                    box(face, 64 - edge, 64, 0, 64, z, z + THICKNESS));
            int sides = mask & (LEFT | RIGHT);
            if (sides != 0 && (rim == RIM || sides != (LEFT | RIGHT))) {
                int x = sides == RIGHT ? 64 - rim - THICKNESS : rim;
                int width = sides == (LEFT | RIGHT) ? 64 - edge * 2 : 64 - rim;
                int hinge = z - (edge - rim);
                int height = (mask & TOP) != 0 ? 64 - RIM : 64;
                shape = VoxelShapes.union(shape, box(face, x, x + THICKNESS, 0, height, hinge - width, hinge));
            }
            row[mask] = shape;
        }
        return row;
    }

    public static Mount mount(BlockState state) {
        var choice = state.get(OFFSET);
        return choice == Mount.CENTRE && fitted(state) ? Mount.ARCH : choice;
    }

    private static BlockState behind(BlockView world, BlockPos pos, BlockState state) {
        if (world == null || pos == null || !mount(state).recessed()
                || world instanceof ServerWorld server && !server.getServer().isOnThread()) return null;
        return JoineryBlock.read(world, pos.offset(state.get(FACING).getOpposite()));
    }

    // Manual arch offsets can still follow the backing while the door is incomplete.
    private static boolean georgian(BlockState support, Direction front) {
        return "georgian".equals(ArchDoorFit.style(support)) && support.get(FACING).getAxis() == front.getAxis();
    }

    private static int depth(BlockState state, BlockState support) {
        var offset = mount(state);
        if (offset != Mount.ARCH) return offset.depth;
        return switch (state.get(FITTED)) {
            case GEORGIAN -> GEORGIAN_DEPTH;
            case STANDARD -> offset.depth;
            case NONE -> georgian(support, state.get(FACING)) ? GEORGIAN_DEPTH : offset.depth;
        };
    }

    public static int depth(BlockView world, BlockPos pos, BlockState state) {
        return depth(state, !fitted(state) && mount(state) == Mount.ARCH ? behind(world, pos, state) : null);
    }

    // Keep the ordinary rim for single leaves and for cells without a hinge.
    public static int rim(BlockView world, BlockPos pos, BlockState state, int mask) {
        int sides = mask & (LEFT | RIGHT);
        if (sides == 0 || sides == (LEFT | RIGHT)) return RIM;
        return rim(behind(world, pos, state), state.get(FACING));
    }

    private static int rim(BlockState support, Direction front) {
        if (support != null && support.getBlock() instanceof JoineryBlock frame
                && support.get(FACING).getAxis() == front.getAxis())
            return Math.max(RIM, Math.min(32, frame.jamb(support)));
        if (!ArchDoorFit.aligned(support, front)) return RIM;
        // The stone and timber versions share the same authored arch profiles.
        int width = ArchDoorFit.stoneWidth(support);
        return switch (ArchDoorFit.style(support)) {
            case "georgian" -> 11;
            case "modern", "gothic" -> width < 2 || width > 6 ? RIM :
                    JoineryLayout.forDesign(ArchDoorFit.style(support), "arch").baseJamb(width);
            default -> RIM;
        };
    }

    public static VoxelShape archShape(BlockView world, BlockPos at, Direction front) {
        var frame = JoineryBlock.read(world, at);
        if (!ArchDoorFit.aligned(frame, front)
                || frame.getBlock() instanceof JoineryBlock block && block.index(frame) < 0) return VoxelShapes.empty();
        return frame.getCollisionShape(world, at);
    }

    // X runs from the viewer's left to right. Z is measured inwards from the front.
    private static VoxelShape box(Direction face, double x0, double x1, double y0, double y1, double z0, double z1) {
        return switch (face) {
            case NORTH -> VoxelShapes.cuboid(1-x1/64, y0/64, z0/64, 1-x0/64, y1/64, z1/64);
            case SOUTH -> VoxelShapes.cuboid(x0/64, y0/64, 1-z1/64, x1/64, y1/64, 1-z0/64);
            case WEST -> VoxelShapes.cuboid(z0/64, y0/64, x0/64, z1/64, y1/64, x1/64);
            case EAST -> VoxelShapes.cuboid(1-z1/64, y0/64, 1-x1/64, 1-z0/64, y1/64, 1-x0/64);
            default -> throw new IllegalArgumentException();
        };
    }

    private final String wood, style;
    PanelDoorBlock(Settings settings, String wood, String style) {
        super(settings.nonOpaque().dynamicBounds().suffocates((s,w,p) -> false).blockVision((s,w,p) -> false)
                .solidBlock((s,w,p) -> false).allowsSpawning((s,w,p,e) -> false));
        this.wood = wood;
        this.style = style;
        setDefaultState(getDefaultState().with(FACING, Direction.NORTH).with(OPEN, false).with(OFFSET, Mount.CENTRE).with(FITTED, Fit.NONE).with(PanellingBlock.PART, PanellingBlock.Part.SINGLE));
    }

    public String path() { return wood + "_" + style + "_panel_door"; }
    public String wood() { return wood; }
    public String style() { return style; }

    @Override protected void appendProperties(StateManager.Builder<Block,BlockState> builder) {
        builder.add(FACING, OPEN, OFFSET, PanellingBlock.PART, FITTED);
    }

    @Override public void onPlaced(World world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (world instanceof ServerWorld server && placer instanceof PlayerEntity player)
            ArchDoorEvents.placed(server, pos, player);
    }

    @Override public BlockState getPlacementState(ItemPlacementContext context) {
        var world = context.getWorld();
        var pos = context.getBlockPos();
        var state = placement(world, pos, context.getSide(), context.getHorizontalPlayerFacing().getOpposite())
                .with(FITTED, Fit.NONE);
        if (mount(state).recessed()) {
            var reveal = pos.offset(state.get(FACING).getOpposite());
            if (!world.isInBuildLimit(reveal) || !world.isChunkLoaded(reveal)
                    || context.getPlayer() != null && !world.canPlayerModifyAt(context.getPlayer(), reveal)) return null;
        }
        return join(state, world, pos);
    }

    BlockState placement(BlockView world, BlockPos pos, Direction side, Direction front) {
        var support = world.getBlockState(pos.offset(side.getOpposite()));
        // A click on either broad face of a jamb is unambiguous, including
        // when the player is building from an oblique angle.
        if (side.getAxis().isHorizontal() && ArchDoorFit.aligned(support, side)) front = side;
        if (support.isOf(this) && support.get(FACING).getAxis() != side.getAxis()) return support;
        var left = front.rotateYClockwise();
        for (var dir : new Direction[]{Direction.DOWN, Direction.UP, left, left.getOpposite()}) {
            var near = world.getBlockState(pos.offset(dir));
            if (near.isOf(this) && near.get(FACING).getAxis() == front.getAxis()) return near;
        }
        // A first piece can also be placed on the floor while looking along
        // the wall. Only infer a side if there is a single compatible arch.
        if (!ArchDoorFit.aligned(JoineryBlock.read(world, pos.offset(front.getOpposite())), front)) {
            Direction inferred = null;
            for (var sideToArch : Direction.Type.HORIZONTAL) {
                if (!ArchDoorFit.aligned(JoineryBlock.read(world, pos.offset(sideToArch)), sideToArch)) continue;
                if (inferred != null) return getDefaultState().with(FACING, front);
                inferred = sideToArch.getOpposite();
            }
            if (inferred != null) front = inferred;
        }
        return getDefaultState().with(FACING, front);
    }

    private static BlockState join(BlockState state, BlockView world, BlockPos pos) {
        var above = world.getBlockState(pos.up());
        var below = world.getBlockState(pos.down());
        boolean up = samePanel(state, above), down = samePanel(state, below);
        return PanellingBlock.select(state, above, down, up,
                down && below.get(PanellingBlock.PART).hasBelow(), up && above.get(PanellingBlock.PART).hasAbove());
    }

    @Override public BlockState getStateForNeighborUpdate(BlockState state, Direction side, BlockState neighbour,
                                                         WorldAccess world, BlockPos pos, BlockPos neighbourPos) {
        // Ordinary infill (stone to air or vice versa) is not an arch edit.
        // Queue only the affected door, with no world reads during the update.
        if (side == state.get(FACING).getOpposite() && world instanceof ServerWorld server)
            ArchDoorEvents.placed(server, pos, null);
        return side.getAxis().isVertical() ? join(state, world, pos) : state;
    }

    @Override public BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override public BlockState mirror(BlockState state, BlockMirror mirror) {
        return state.with(FACING, mirror.apply(state.get(FACING)));
    }

    public static VoxelShape closed(BlockState state) {
        return closed(state, null);
    }

    static VoxelShape closed(BlockState state, BlockState support) {
        int slot = depth(state, support) == GEORGIAN_DEPTH ? GEORGIAN_SLOT : mount(state).ordinal();
        return SHAPES[state.get(FACING).getHorizontal()][slot][16];
    }

    public static VoxelShape closed(BlockView world, BlockPos pos, BlockState state) {
        return !fitted(state) && mount(state) == Mount.ARCH ? closed(state, behind(world, pos, state)) : closed(state);
    }

    @Override public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        if (!state.get(OPEN)) return closed(world, pos, state);
        if (world instanceof ServerWorld server && !server.getServer().isOnThread()) world = null;
        int mask = frameMask(state, world, pos);
        int sides = mask & (LEFT | RIGHT);
        boolean hinged = sides == LEFT || sides == RIGHT;
        var support = hinged || (!fitted(state) && mount(state) == Mount.ARCH) ? behind(world, pos, state) : null;
        var face = state.get(FACING);
        int rim = hinged ? rim(support, face) : RIM;
        int depth = depth(state, support);
        if (rim == RIM) {
            int slot = depth == GEORGIAN_DEPTH ? GEORGIAN_SLOT : mount(state).ordinal();
            return SHAPES[face.getHorizontal()][slot][mask];
        }
        int key = ((depth * 64 + rim) * 4) + face.getHorizontal();
        return RECESSED.computeIfAbsent(key, k -> frames(face, depth, rim))[mask];
    }

    @Override public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        return VoxelShapes.empty();
    }
    @Override public boolean isTransparent(BlockState state, BlockView world, BlockPos pos) { return true; }
    @Override public int getOpacity(BlockState state, BlockView world, BlockPos pos) { return 0; }
    @Override public boolean canPathfindThrough(BlockState state, NavigationType type) {
        return state.get(OPEN) && type != NavigationType.WATER;
    }

    @Override public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        Hand hand = Hand.MAIN_HAND;
        return useDoor(state, world, pos, player, hand, hit);
    }
}
