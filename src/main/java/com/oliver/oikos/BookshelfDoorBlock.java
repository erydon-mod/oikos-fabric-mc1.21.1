package com.oliver.oikos;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.pathing.NavigationType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.event.GameEvent;

import java.util.ArrayList;

/** A connected panel keeps its placement side and can be operated from either room. */
public final class BookshelfDoorBlock extends BookshelfBlock {
    public static final BooleanProperty OPEN = Properties.OPEN;
    public static final BooleanProperty SWING_BACK = BooleanProperty.of("swing_back");
    public static final int LEFT = 1, RIGHT = 2, TOP = 4, BOTTOM = 8;
    private static final int ALL = LEFT | RIGHT | TOP | BOTTOM;
    private static final DoorFrames[] FRAMES = frames();
    private static final ThreadLocal<BlockPos.Mutable> FRAME_PROBE = ThreadLocal.withInitial(BlockPos.Mutable::new);
    private final BookshelfBlock shelf;

    public BookshelfDoorBlock(Settings settings) {
        this(settings, null);
    }

    public BookshelfDoorBlock(Settings settings, BookshelfBlock shelf) {
        // The rear of the cell is a passage even when the door is shut.
        super(settings.dynamicBounds().nonOpaque()
                .solidBlock((state, world, pos) -> false)
                .suffocates((state, world, pos) -> false)
                .blockVision((state, world, pos) -> false)
                .allowsSpawning((state, world, pos, type) -> false));
        this.shelf = shelf;
        setDefaultState(getDefaultState().with(OPEN, false).with(SWING_BACK, false));
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        super.appendProperties(builder);
        builder.add(OPEN, SWING_BACK);
    }

    public boolean matches(Block block) {
        return shelf == block;
    }

    public static boolean isOpen(BlockState state) {
        return isDoor(state) && state.get(OPEN);
    }

    public static boolean isDoor(BlockState state) {
        return state != null && (state.getBlock() instanceof BookshelfDoorBlock || state.getBlock() instanceof PanelDoorBlock);
    }

    public static boolean reversed(BlockState state) {
        return state.contains(SWING_BACK) && state.get(SWING_BACK);
    }

    public static Direction openingSide(BlockState state) {
        Direction front = state.get(FACING);
        return state.get(OPEN) && reversed(state) ? front.getOpposite() : front;
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext context) {
        return alignPlacement(super.getPlacementState(context), context.getWorld(), context.getBlockPos(),
                context.getSide());
    }

    static BlockState alignPlacement(BlockState placed, BlockView world, BlockPos pos, Direction clickedFace) {
        // A deliberate stack inherits the clicked door even when the player stands side-on.
        Direction first = clickedFace == Direction.DOWN ? Direction.UP : Direction.DOWN;
        Direction left = placed.get(FACING).rotateYClockwise();
        var probe = new BlockPos.Mutable();
        for (Direction side : new Direction[]{first, first.getOpposite(), left, left.getOpposite()}) {
            probe.set(pos, side);
            if (world instanceof World level && (!level.isInBuildLimit(probe) || !level.isChunkLoaded(probe))) continue;
            BlockState neighbour = world.getBlockState(probe);
            boolean stacked = side == first && clickedFace.getAxis().isVertical() && neighbour.isOf(placed.getBlock());
            if (stacked || samePanel(placed, neighbour)) return placed.with(FACING, openingSide(neighbour));
        }
        return placed;
    }

    public static boolean samePanel(BlockState a, BlockState b) {
        if (b == null || !isDoor(a) || !b.isOf(a.getBlock())) return false;
        if (a.getBlock() instanceof PanelDoorBlock) return a.get(FACING) == b.get(FACING)
                && a.get(PanelDoorBlock.OFFSET) == b.get(PanelDoorBlock.OFFSET);
        return a.get(FACING).getAxis() == b.get(FACING).getAxis();
    }

    /** Frame bits are relative to the chosen front, even for a reversed neighbour. */
    public static int frameMask(BlockState state, BlockView world, BlockPos pos) {
        if (world == null || pos == null) return ALL;
        Direction left = state.get(FACING).rotateYClockwise();
        var probe = FRAME_PROBE.get();
        int mask = ALL;
        if (continues(state, world, probe.set(pos, left))) mask &= ~LEFT;
        if (continues(state, world, probe.set(pos, left.getOpposite()))) mask &= ~RIGHT;
        if (continues(state, world, probe.set(pos, Direction.UP))) mask &= ~TOP;
        if (continues(state, world, probe.set(pos, Direction.DOWN))) mask &= ~BOTTOM;
        return mask;
    }

    private static boolean continues(BlockState state, BlockView world, BlockPos pos) {
        if (world instanceof World level && (!level.isInBuildLimit(pos) || !level.isChunkLoaded(pos))) return false;
        BlockState neighbour = world.getBlockState(pos);
        return samePanel(state, neighbour) && state.get(OPEN).equals(neighbour.get(OPEN));
    }

    private record Frame(VoxelShape casing, VoxelShape collision) {}
    private record DoorFrames(Frame closed, Frame[] open) {}

    public static int reversed(int mask) {
        return (mask & (TOP | BOTTOM)) | (mask & LEFT) << 1 | (mask & RIGHT) >> 1;
    }

    private static DoorFrames[] frames() {
        var frames = new DoorFrames[4];
        for (Direction front : Direction.Type.HORIZONTAL) {
            var slab = part(front, 0, 0, 64, 64);
            var top = part(front, 0, 61, 64, 64);
            var bottom = part(front, 0, 0, 64, 3);
            boolean leftLow = front.rotateYClockwise().getDirection() == Direction.AxisDirection.NEGATIVE;
            var left = leftLow ? part(front, 0, 0, 3, 64) : part(front, 61, 0, 64, 64);
            var right = leftLow ? part(front, 61, 0, 64, 64) : part(front, 0, 0, 3, 64);
            // Both jambs in one cell put the single leaf on the left of the swing side.
            var leaves = new VoxelShape[]{VoxelShapes.empty(), leaf(front, leftLow, DoorSwing.WIDE),
                    leaf(front, !leftLow, DoorSwing.WIDE), leaf(front, leftLow, DoorSwing.NARROW)};
            var open = new Frame[ALL + 1];
            for (int mask = 0; mask <= ALL; mask++) {
                var shape = VoxelShapes.union(
                        (mask & LEFT) != 0 ? left : VoxelShapes.empty(),
                        (mask & RIGHT) != 0 ? right : VoxelShapes.empty(),
                        (mask & TOP) != 0 ? top : VoxelShapes.empty(),
                        (mask & BOTTOM) != 0 ? bottom : VoxelShapes.empty());
                var leaf = leaves[mask & (LEFT | RIGHT)];
                open[mask] = new Frame(shape, leaf.isEmpty() ? shape
                        : VoxelShapes.combine(shape, leaf, BooleanBiFunction.OR));
            }
            frames[front.getHorizontal()] = new DoorFrames(new Frame(slab, slab), open);
        }
        return frames;
    }

    private static VoxelShape leaf(Direction side, boolean low, DoorSwing swing) {
        boolean ns = side.getAxis() == Direction.Axis.Z;
        boolean positive = side == Direction.EAST || side == Direction.SOUTH;
        if (swing == DoorSwing.NARROW) {
            // A 90-degree leaf sits completely outside the passage, flush with the jamb.
            double x = low ? 3 / 64.0 - DoorSwing.DEPTH : 61 / 64.0;
            double z = positive ? 1 : -swing.width;
            return ns ? VoxelShapes.cuboid(x, 0, z, x + DoorSwing.DEPTH, 1, z + swing.width)
                    : VoxelShapes.cuboid(z, 0, x, z + swing.width, 1, x + DoorSwing.DEPTH);
        }
        double end = swing.width * swing.sin + DoorSwing.DEPTH * swing.cos;
        var shape = VoxelShapes.empty();
        // Intersect the rotated rectangle with 1/16-block strips parallel to the
        // wall. The extrema of across = cos*s - sin*t occur at maximum t and s.
        for (double d0 = 0; d0 < end; d0 += 1 / 16.0) {
            double d1 = Math.min(d0 + 1 / 16.0, end);
            double tMax = Math.min(DoorSwing.DEPTH, d1 / swing.cos);
            double sMax = Math.min(swing.width, d1 / swing.sin);
            double sMin = Math.max(0, (d0 - tMax * swing.cos) / swing.sin);
            double tMin = Math.max(0, (d0 - sMax * swing.sin) / swing.cos);
            double a = 3 / 64.0 + swing.cos * sMin - swing.sin * tMax;
            double b = 3 / 64.0 + swing.cos * sMax - swing.sin * tMin;
            double x0 = low ? a : 1 - b, x1 = low ? b : 1 - a;
            double z0 = positive ? 1 + d0 : -d1, z1 = positive ? 1 + d1 : -d0;
            var strip = ns ? VoxelShapes.cuboid(x0, 0, z0, x1, 1, z1)
                    : VoxelShapes.cuboid(z0, 0, x0, z1, 1, x1);
            shape = VoxelShapes.combine(shape, strip, BooleanBiFunction.OR);
        }
        return shape;
    }

    // The closed case and every strip of its frame occupy the same front quarter.
    private static VoxelShape part(Direction front, double x, double y, double x2, double y2) {
        double z = front.getDirection() == Direction.AxisDirection.POSITIVE ? 1 - DoorSwing.DEPTH : 0;
        double z2 = z + DoorSwing.DEPTH;
        return front.getAxis() == Direction.Axis.Z
                ? VoxelShapes.cuboid(x / 64, y / 64, z, x2 / 64, y2 / 64, z2)
                : VoxelShapes.cuboid(z, y / 64, x / 64, z2, y2 / 64, x2 / 64);
    }

    private static Frame frame(BlockState state, BlockView world, BlockPos pos) {
        DoorFrames frames = FRAMES[openingSide(state).getHorizontal()];
        if (!state.get(OPEN)) return frames.closed;
        int mask = frameMask(state, world, pos);
        if (state.get(SWING_BACK)) mask = reversed(mask);
        return frames.open[mask];
    }

    @Override
    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return frame(state, world, pos).collision;
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return frame(state, world, pos).collision;
    }

    @Override
    public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        // Open strips depend on the adjacent doorway. Do not resolve them
        // from a lighting worker while the adjacent chunk is waiting for light.
        return state.get(OPEN) ? VoxelShapes.empty() : FRAMES[state.get(FACING).getHorizontal()].closed.casing;
    }

    @Override
    public boolean isTransparent(BlockState state, BlockView world, BlockPos pos) {
        return true;
    }

    @Override
    public int getOpacity(BlockState state, BlockView world, BlockPos pos) {
        return 0;
    }

    @Override
    public float getAmbientOcclusionLightLevel(BlockState state, BlockView world, BlockPos pos) {
        return 1.0f;
    }

    @Override
    public boolean canPathfindThrough(BlockState state, NavigationType type) {
        return state.get(OPEN) && type != NavigationType.WATER;
    }

    @Override
    public boolean canMobSpawnInside(BlockState state) {
        return state.get(OPEN);
    }

    @Override
    public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        Hand hand = Hand.MAIN_HAND;
        return useDoor(state, world, pos, player, hand, hit);
    }

    static ActionResult useDoor(BlockState state, World world, BlockPos pos, PlayerEntity player,
                                Hand hand, BlockHitResult hit) {
        if (hit.getSide().getAxis().isVertical() || !PrimaryUse.available(state, player, hand))
            return ActionResult.PASS;
        if (world.isClient) return ActionResult.SUCCESS;
        if (!player.canModifyBlocks() || !togglePanel(new ServerPanel(world, player, false), pos)) {
            return ActionResult.FAIL;
        }
        boolean opening = !state.get(OPEN);
        world.playSound(null, pos, opening ? SoundEvents.BLOCK_WOODEN_DOOR_OPEN : SoundEvents.BLOCK_WOODEN_DOOR_CLOSE,
                SoundCategory.BLOCKS, 1.0f, 1.0f);
        world.emitGameEvent(player, opening ? GameEvent.BLOCK_OPEN : GameEvent.BLOCK_CLOSE, pos);
        return ActionResult.CONSUME;
    }

    interface PanelAccess {
        boolean inBounds(BlockPos pos);
        boolean loaded(BlockPos pos);
        BlockState state(BlockPos pos);
        boolean mayModify(BlockPos pos);
        boolean occupied(Box closing);
        boolean set(BlockPos pos, BlockState state);
    }

    record ServerPanel(World world, PlayerEntity player, boolean forced) implements PanelAccess {
        public boolean inBounds(BlockPos pos) { return world.isInBuildLimit(pos); }
        public boolean loaded(BlockPos pos) { return world.isChunkLoaded(pos); }
        public BlockState state(BlockPos pos) { return world.getBlockState(pos); }
        public boolean mayModify(BlockPos pos) { return world.canPlayerModifyAt(player, pos); }

        public boolean occupied(Box closing) {
            return !world.getEntitiesByClass(LivingEntity.class, closing,
                    entity -> entity.isAlive() && !entity.isSpectator()).isEmpty();
        }

        public boolean set(BlockPos pos, BlockState state) {
            return world.setBlockState(pos, state, forced ? Block.NOTIFY_LISTENERS | Block.FORCE_STATE : Block.NOTIFY_ALL);
        }
    }

    record Cell(BlockPos pos, BlockState before) {
        BlockState after(boolean opening, Direction swing) {
            if (before.getBlock() instanceof PanelDoorBlock) return before.with(OPEN, opening);
            // Align any reversed cells from old saves when the panel settles shut.
            return opening ? before.with(OPEN, true).with(SWING_BACK, before.get(FACING) != swing)
                    : before.with(OPEN, false).with(FACING, swing).with(SWING_BACK, false);
        }
    }

    static boolean togglePanel(PanelAccess world, BlockPos pos) {
        return editPanel(world, pos, null);
    }

    // An arch mount places the physical leaf in the reveal one block behind
    // the owner. Check the destination too, including on a wide facing flip.
    private static boolean mayReachReveal(PanelAccess world, BlockPos pos, BlockState state) {
        if (!(state.getBlock() instanceof PanelDoorBlock)
                || !PanelDoorBlock.mount(state).recessed()) return true;
        var reveal = pos.offset(state.get(FACING).getOpposite());
        return world.inBounds(reveal) && world.loaded(reveal) && world.mayModify(reveal);
    }

    // Both callers preflight the backing cell with mayReachReveal before reading it.
    private static VoxelShape closingPanel(PanelAccess world, BlockPos pos, BlockState target) {
        if (PanelDoorBlock.fitted(target) || PanelDoorBlock.mount(target) != PanelDoorBlock.Mount.ARCH)
            return PanelDoorBlock.closed(target);
        return PanelDoorBlock.closed(target, world.state(pos.offset(target.get(FACING).getOpposite())));
    }

    static boolean editPanel(PanelAccess world, BlockPos pos, BlockState edit) {
        if (!world.inBounds(pos) || !world.loaded(pos)) return false;
        BlockState start = world.state(pos);
        if (!isDoor(start)) return false;
        boolean opening = !start.get(OPEN);
        Direction front = start.get(FACING);
        Direction left = front.rotateYClockwise();
        Direction[] plane = {Direction.UP, Direction.DOWN, left, left.getOpposite()};
        var seen = new LongOpenHashSet();
        var panel = new ArrayList<Cell>();
        seen.add(pos.asLong());
        Cell anchor = new Cell(pos.toImmutable(), start);
        panel.add(anchor);

        // The growing list is also the traversal queue. An unloaded edge could hide
        // more of the same door, so preflight every reachable cell before writing.
        var probe = new BlockPos.Mutable();
        for (int i = 0; i < panel.size(); i++) {
            Cell cell = panel.get(i);
            // Old saves and pasted panels can mix facings. Pick a stable bottom
            // corner (Y, then Z, then X) regardless of which piece was clicked.
            if (cell.pos.compareTo(anchor.pos) < 0) anchor = cell;
            if (!world.mayModify(cell.pos) || !mayReachReveal(world, cell.pos, cell.before)) return false;
            for (Direction side : plane) {
                probe.set(cell.pos, side);
                if (!world.inBounds(probe) || !seen.add(probe.asLong())) continue;
                if (!world.loaded(probe)) return false;
                var state = world.state(probe);
                if (samePanel(start, state)) panel.add(new Cell(probe.toImmutable(), state));
            }
        }

        Direction swing = openingSide(anchor.before);
        if (edit != null && edit.get(OPEN).equals(start.get(OPEN))) {
            // A quarter turn would split a wide doorway into unrelated columns.
            boolean wide = panel.stream().anyMatch(c -> c.pos.getX() != pos.getX() || c.pos.getZ() != pos.getZ());
            var target = wide && edit.get(FACING) != front ? edit.with(FACING, front.getOpposite()) : edit;
            if (target.getBlock() instanceof PanelDoorBlock) return remount(world, panel, target.with(PanelDoorBlock.FITTED, PanelDoorBlock.Fit.NONE));
            if (!target.get(OPEN)) {
                var closing = FRAMES[target.get(FACING).getHorizontal()].closed.collision;
                for (Cell cell : panel) {
                    if (world.occupied(closing.getBoundingBox().offset(cell.pos))) return false;
                }
            }
            return writePanel(world, panel, cell -> target);
        }
        if (!opening) {
            boolean flush = start.getBlock() instanceof PanelDoorBlock
                    && PanelDoorBlock.mount(start) == PanelDoorBlock.Mount.ARCH;
            VoxelShape slab = start.getBlock() instanceof PanelDoorBlock
                    ? closingPanel(world, pos, start)
                    : FRAMES[swing.getHorizontal()].closed.collision;
            Box closing = slab.getBoundingBox();
            // The slab fills each cell horizontally along the panel and vertically.
            // A solid rectangle needs just one entity query. Keep exact per-cell
            // checks for irregular doors so occupants in gaps never block closure.
            int x0 = pos.getX(), x1 = x0, z0 = pos.getZ(), z1 = z0;
            int y0 = anchor.pos.getY(), y1 = y0;
            boolean sameDepth = true;
            for (Cell cell : panel) {
                // A partial or mixed arch can seat the adjoining cells on different planes.
                if (flush && sameDepth && !cell.pos.equals(pos))
                    sameDepth = closingPanel(world, cell.pos, start) == slab;
                x0 = Math.min(x0, cell.pos.getX());
                x1 = Math.max(x1, cell.pos.getX());
                z0 = Math.min(z0, cell.pos.getZ());
                z1 = Math.max(z1, cell.pos.getZ());
                y1 = Math.max(y1, cell.pos.getY());
            }
            if (sameDepth && (long) (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1) == panel.size()) {
                if (world.occupied(new Box(x0 + closing.minX, y0 + closing.minY, z0 + closing.minZ,
                        x1 + closing.maxX, y1 + closing.maxY, z1 + closing.maxZ))) return false;
            } else {
                for (Cell cell : panel) {
                    Box box = sameDepth ? closing : closingPanel(world, cell.pos, start).getBoundingBox();
                    if (world.occupied(box.offset(cell.pos))) return false;
                }
            }
        }
        return writePanel(world, panel, cell -> cell.after(opening, swing));
    }

    // A new offset or facing can join previously separate doors. The stick
    // uses FORCE_STATE, so include the new neighbours and reselect the vertical
    // carving from the final layout before committing any part of the edit.
    private static boolean remount(PanelAccess world, ArrayList<Cell> panel, BlockState target) {
        var left = target.get(FACING).rotateYClockwise();
        var plane = new Direction[]{Direction.UP, Direction.DOWN, left, left.getOpposite()};
        var positions = new LongOpenHashSet();
        for (Cell cell : panel) positions.add(cell.pos.asLong());
        for (int i = 0; i < panel.size(); i++) {
            var pos = panel.get(i).pos;
            if (!mayReachReveal(world, pos, target)) return false;
            if (!target.get(OPEN) && world.occupied(closingPanel(world, pos, target).getBoundingBox().offset(pos))) return false;
            for (var side : plane) {
                var at = pos.offset(side);
                if (!world.inBounds(at) || positions.contains(at.asLong())) continue;
                if (!world.loaded(at)) return false;
                var other = world.state(at);
                if (!samePanel(target, other)) continue;
                if (!world.mayModify(at)) return false;
                positions.add(at.asLong());
                panel.add(new Cell(at, other));
            }
        }
        return writePanel(world, panel, cell -> {
            var pos = cell.pos;
            boolean down = positions.contains(pos.down().asLong()), up = positions.contains(pos.up().asLong());
            return PanellingBlock.select(target, target, down, up,
                    down && positions.contains(pos.down(2).asLong()), up && positions.contains(pos.up(2).asLong()));
        });
    }

    static boolean writePanel(PanelAccess world, ArrayList<Cell> panel,
                                      java.util.function.Function<Cell, BlockState> next) {
        for (int i = 0; i < panel.size(); i++) {
            Cell cell = panel.get(i);
            BlockState after = next.apply(cell);
            if (world.loaded(cell.pos) && world.state(cell.pos) == cell.before
                    && (cell.before == after || world.set(cell.pos, after))) {
                continue;
            }
            // A neighbour update or write refusal must not leave half a panel toggled.
            // Only undo our own writes, preserving unrelated replacements.
            for (int j = i - 1; j >= 0; j--) {
                Cell old = panel.get(j);
                BlockState written = next.apply(old);
                if (old.before != written && world.loaded(old.pos) && world.state(old.pos) == written) {
                    world.set(old.pos, old.before);
                }
            }
            return false;
        }
        return true;
    }
}
