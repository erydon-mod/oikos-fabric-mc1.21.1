package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.function.BiConsumer;

/** The block stores one ERYDON section. Only structural edits reselect the
 * affected run. Terrain workers, light propagation and collision never scan it. */
public abstract class JoineryBlock extends FurnitureBlock {
    public final String wood, style, form;
    public static final IntProperty LAYERS = Properties.LAYERS;
    public static final int LEFT = 1, RIGHT = 2, ABOVE = 4, BELOW = 8;
    // Keep 1.0.37's three jamb values readable until the run is next edited.
    private static final int FIRST = 3;
    private static final ThreadLocal<Set<BlockPos>> TURNING = new ThreadLocal<>();
    private final JoineryLayout layout;
    private final IntProperty section;

    static JoineryBlock create(Settings settings, String wood, String style, String kind) {
        boolean layered = kind.equals("arch_layer");
        String form = layered ? "arch" : kind;
        var layout = JoineryLayout.forDesign(style, form);
        var property = IntProperty.of("jamb", 0, FIRST + layout.size() - 1);
        return new JoineryBlock(settings, wood, style, form, layout, property) {
            @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
                builder.add(FACING, property);
                if (layered) builder.add(LAYERS);
            }
        };
    }

    private JoineryBlock(Settings settings, String wood, String style, String form,
                         JoineryLayout layout, IntProperty section) {
        super(settings.nonOpaque().dynamicBounds());
        this.wood = wood;
        this.style = style;
        this.form = form;
        this.layout = layout;
        this.section = section;
        var initial = getDefaultState().with(FACING, Direction.NORTH).with(section, 0);
        setDefaultState(initial.contains(LAYERS) ? initial.with(LAYERS, 1) : initial);
    }

    public static int depth(BlockState state) {
        return state.contains(LAYERS) ? state.get(LAYERS) : 8;
    }

    @Nullable BlockState grow(BlockState state, Direction side, ItemStack item, boolean direct, boolean sneak) {
        // BlockItem also probes the next cell when the targeted face cannot grow.
        int layers = depth(state);
        if (sneak || !direct || layers >= 8 || !item.isOf(asItem()) || side != state.get(FACING)) return null;
        return state.with(LAYERS, layers + 1);
    }

    private @Nullable BlockState grow(BlockState state, ItemPlacementContext context) {
        return grow(state, context.getSide(), context.getStack(), context.canReplaceExisting(),
                context.shouldCancelInteraction());
    }

    @Override public boolean canReplace(BlockState state, ItemPlacementContext context) {
        return state.contains(LAYERS) ? grow(state, context) != null : super.canReplace(state, context);
    }

    @Override public @Nullable BlockState getPlacementState(ItemPlacementContext context) {
        var side = context.getSide();
        var pos = context.getBlockPos();
        if (getDefaultState().contains(LAYERS)) {
            var existing = context.getWorld().getBlockState(pos);
            if (existing.isOf(this)) return grow(existing, context);
        }
        var support = context.getWorld().getBlockState(pos.offset(side.getOpposite()));
        return placement(side, context.getHorizontalPlayerFacing(), support);
    }

    BlockState placement(Direction side, Direction player, BlockState support) {
        var state = getDefaultState();
        if (support.isOf(this) && support.get(FACING).getAxis() != side.getAxis())
            return state.with(FACING, support.get(FACING));
        if (state.contains(LAYERS)) {
            // Arch facing points out of the wall. Vertical boards store their anchor instead.
            if (support.getBlock() instanceof WoodLayerBlock board && board.kind() == WoodLayerBlock.Kind.VERTICAL
                    && support.get(FACING).getAxis() != side.getAxis())
                return state.with(FACING, support.get(FACING).getOpposite());
            if (side.getAxis().isHorizontal()) return state.with(FACING, side);
        }
        return state.with(FACING, player.getOpposite());
    }

    @Override public BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override public BlockState mirror(BlockState state, BlockMirror mirror) {
        if (mirror == BlockMirror.NONE || !state.contains(LAYERS)) return super.mirror(state, mirror);
        int part = state.get(section);
        int reversed = part >= FIRST ? FIRST + layout.reflected(part - FIRST)
                : part == LEFT ? RIGHT : part == RIGHT ? LEFT : 0;
        return state.with(FACING, mirror.apply(state.get(FACING))).with(section, reversed);
    }

    private static boolean same(BlockState a, BlockState b) {
        return b != null && b.isOf(a.getBlock()) && a.get(FACING) == b.get(FACING);
    }

    static BlockState read(BlockView view, BlockPos pos) {
        if (view instanceof World world && (!world.isInBuildLimit(pos) || !world.isChunkLoaded(pos))) return null;
        return view.getBlockState(pos);
    }

    // The same Modern section can be a one-row niche or the crown of a taller run.
    // Only a free bottom edge needs a timber floor. A solid support owns its own top.
    public static VoxelShape exposedAlcoveBase(BlockView world, BlockPos pos, BlockState state) {
        if (world == null || pos == null) return VoxelShapes.fullCube();
        var below = pos.down();
        var support = read(world, below);
        if (support == null || support.isAir()) return VoxelShapes.fullCube();
        if (same(state, support)) return VoxelShapes.empty();
        var cover = support.getCullingFace(world, below, Direction.UP);
        if (cover.isEmpty()) return VoxelShapes.fullCube();
        if (Block.isShapeFullCube(cover)) return VoxelShapes.empty();
        return VoxelShapes.combineAndSimplify(VoxelShapes.fullCube(), cover, BooleanBiFunction.ONLY_FIRST);
    }

    @Override public void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState old, boolean notify) {
        if (world.isClient || same(state, old) || turning(pos)) return;
        reflow(world, pos, state, new HashSet<>(), (at, next) ->
                world.setBlockState(at, next, NOTIFY_LISTENERS | FORCE_STATE));
    }

    @Override public void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState next, boolean moved) {
        super.onStateReplaced(state, world, pos, next, moved);
        if (world.isClient || same(state, next) || turning(pos)) return;
        var visited = new HashSet<BlockPos>();
        var right = state.get(FACING).rotateYCounterclockwise();
        for (var side : new Direction[]{right, right.getOpposite(), Direction.DOWN, Direction.UP}) {
            reflow(world, pos.offset(side), state, visited, (at, update) ->
                    world.setBlockState(at, update, NOTIFY_LISTENERS | FORCE_STATE));
        }
    }

    private static boolean turning(BlockPos pos) {
        var editing = TURNING.get();
        return editing != null && editing.contains(pos);
    }

    // A single pillar can turn by a quarter. Wider assemblies must reverse
    // in their own plane or every column would become an isolated pillar.
    boolean editFacing(BookshelfDoorBlock.PanelAccess world, BlockPos seed, Direction requested) {
        if (!world.inBounds(seed) || !world.loaded(seed)) return false;
        var start = world.state(seed);
        if (!start.isOf(this)) return false;
        var right = start.get(FACING).rotateYCounterclockwise();
        var directions = new Direction[]{right, right.getOpposite(), Direction.UP, Direction.DOWN};
        var pending = new ArrayDeque<BlockPos>();
        var seen = new HashSet<BlockPos>();
        var before = new LinkedHashMap<BlockPos,BlockState>();
        pending.add(seed.toImmutable());
        boolean wide = false;
        while (!pending.isEmpty()) {
            var at = pending.remove();
            if (!seen.add(at) || !world.inBounds(at)) continue;
            if (!world.loaded(at)) return false;
            var state = world.state(at);
            if (!same(start,state)) continue;
            if (!world.mayModify(at)) return false;
            wide |= column(seed,at,right) != 0;
            before.put(at,state);
            for (var dir : directions) pending.add(at.offset(dir));
        }
        Direction front = wide ? start.get(FACING).getOpposite() : requested;
        var updates = new LinkedHashMap<BlockPos, BlockState>();
        arrange(before.keySet(),seed,front,(at, value) ->
                updates.put(at,before.get(at).with(FACING,front).with(section,FIRST+value)));
        var previous = TURNING.get();
        TURNING.set(before.keySet());
        try {
            for (var edit : updates.entrySet()) {
                var at = edit.getKey();
                if (world.loaded(at) && world.state(at) == before.get(at) && world.set(at,edit.getValue())) continue;
                for (var undo : updates.entrySet()) {
                    var pos = undo.getKey();
                    if (pos.equals(at)) break;
                    if (world.loaded(pos) && world.state(pos) == undo.getValue()) world.set(pos,before.get(pos));
                }
                return false;
            }
            return true;
        } finally {
            if (previous == null) TURNING.remove();
            else TURNING.set(previous);
        }
    }

    // Horizontal neighbours and the cells above/below share one wall plane.
    // Separate islands after a removal must each select their own edge sections.
    void reflow(BlockView world, BlockPos seed, BlockState state, Set<BlockPos> visited,
                BiConsumer<BlockPos,BlockState> write) {
        var right = state.get(FACING).rotateYCounterclockwise();
        var directions = new Direction[]{right, right.getOpposite(), Direction.UP, Direction.DOWN};
        var pending = new ArrayDeque<BlockPos>();
        var cells = new HashSet<BlockPos>();
        pending.add(seed.toImmutable());
        while (!pending.isEmpty()) {
            var at = pending.remove();
            if (visited.contains(at) || !same(state, read(world,at))) continue;
            visited.add(at);
            cells.add(at);
            for (var dir : directions) pending.add(at.offset(dir));
        }
        if (cells.isEmpty()) return;
        arrange(cells,seed,state.get(FACING),(at, index) -> {
            var old = read(world, at);
            if (!same(state, old)) return;
            var next = old.with(section, FIRST + index);
            if (next != old) write.accept(at, next);
        });
    }

    private void arrange(Set<BlockPos> cells, BlockPos seed, Direction front, BiConsumer<BlockPos,Integer> select) {
        var right = front.rotateYCounterclockwise();
        int first = 0, last = 0, bottom = seed.getY(), top = bottom;
        for (var at : cells) {
            int col = column(seed, at, right);
            first = Math.min(first, col);
            last = Math.max(last, col);
            top = Math.max(top, at.getY());
            bottom = Math.min(bottom, at.getY());
        }
        int width = last - first + 1, height = top - bottom + 1;
        boolean hearth = true;
        if (form.equals("surround") && width >= 3 && height >= 3) {
            for (int x = first; x <= last; x++) {
                if (!cells.contains(seed.offset(right, x).withY(bottom))) {
                    hearth = false;
                    break;
                }
            }
        }
        if (form.equals("alcove")) {
            // Alcoves partition each row independently. Leave a final pair
            // of doubles when a run of triples would end in a single.
            for (var at : cells) {
                if (cells.contains(at.offset(right.getOpposite()))) continue;
                int length = 1;
                while (cells.contains(at.offset(right, length))) length++;
                for (int i = 0; i < length; ) {
                    int remaining = length - i;
                    int span = remaining == 4 ? 2 : Math.min(3, remaining);
                    for (int x = 0; x < span; x++) {
                        var cell = at.offset(right, i + x);
                        int y = cells.contains(cell.up()) ? 1 : 0;
                        int h = y + (cells.contains(cell.down()) ? 2 : 1);
                        select.accept(cell, layout.select(span, h, x, y, true));
                    }
                    i += span;
                }
            }
            return;
        }
        for (var at : cells) {
            int x = column(seed, at, right) - first;
            int w = width;
            if (form.equals("arch")) {
                // Both families start another arch after six columns. Georgian
                // segments are counted from the opposite end of the run.
                boolean georgian = style.equals("georgian");
                if (georgian) x = width - 1 - x;
                w = Math.min(6, width - x / 6 * 6);
                x = georgian ? w - 1 - x % 6 : x % 6;
            }
            select.accept(at, layout.select(w, height, x, top - at.getY(), hearth));
        }
    }

    private static int column(BlockPos origin, BlockPos at, Direction right) {
        return (at.getX() - origin.getX()) * right.getOffsetX() + (at.getZ() - origin.getZ()) * right.getOffsetZ();
    }

    // Legacy and positionless previews use only the adjacent cells. This also
    // keeps old one-sided jambs usable before the first edit selects the run.
    private static int links(BlockView world, BlockPos pos, BlockState state) {
        var left = state.get(FACING).rotateYClockwise();
        return (same(state, read(world, pos.offset(left))) ? LEFT : 0)
                | (same(state, read(world, pos.offset(left.getOpposite()))) ? RIGHT : 0);
    }

    @Override public BlockState getStateForNeighborUpdate(BlockState state, Direction side, BlockState neighbour,
                                                         WorldAccess world, BlockPos pos, BlockPos neighbourPos) {
        if (state.get(section) >= FIRST || form.equals("alcove") || side == Direction.DOWN) return state;
        int code = links(world,pos,state);
        if (code == 0) {
            var above = read(world,pos.up());
            if (same(state, above) && above.get(section) < FIRST) code = above.get(section);
        }
        return state.with(section, code == 3 ? 0 : code);
    }

    public static int mask(BlockView world, BlockPos pos, BlockState state) {
        if (world == null || state == null || pos == null) return 0;
        var frame = (JoineryBlock) state.getBlock();
        int mask = links(world,pos,state);
        var above = read(world,pos.up());
        if (same(state, above)) {
            int old = above.get(frame.section);
            if (mask == 0 && old < FIRST && !frame.form.equals("alcove")) mask = old;
            mask |= ABOVE;
        }
        if (same(state, read(world,pos.down()))) mask |= BELOW;
        return mask;
    }

    public int index(BlockState state) { return state.get(section) - FIRST; }

    public int index(BlockState state, BlockView world, BlockPos pos) {
        int index = index(state);
        if (index >= 0) return index;
        int mask = mask(world,pos,state);
        int x = mask & LEFT, y = (mask & ABOVE) / ABOVE;
        return layout.select(1 + x + (mask & RIGHT) / RIGHT, 1 + y + (mask & BELOW) / BELOW, x, y, true);
    }

    int jamb(BlockState state) { return layout.jamb(index(state)); }

    public int sections() { return layout.size(); }
    public String[] meshes(int index) { return layout.meshes(index); }

    @Override public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return layout.shape(index(state,world,pos),state.get(FACING),false,depth(state));
    }

    public static VoxelShape shadow(BlockState state, BlockView world, BlockPos pos) {
        var frame = (JoineryBlock) state.getBlock();
        return frame.layout.shape(frame.index(state,world,pos), state.get(FACING),true,depth(state));
    }

    @Override
    public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        // Never resolve a legacy jamb from its neighbours during lighting.
        int fixed = index(state);
        return fixed < 0 ? VoxelShapes.empty() : layout.shape(fixed, state.get(FACING), false, depth(state));
    }

    @Override public boolean isTransparent(BlockState state, BlockView world, BlockPos pos) {
        // A few wide arch corners are completely solid. Neither those nor
        // the legacy preview path may query the world during light propagation.
        int fixed = index(state);
        return state.getFluidState().isEmpty() && (fixed < 0
                || !Block.isShapeFullCube(layout.shape(fixed, state.get(FACING), false, depth(state))));
    }

    @Override public int getOpacity(BlockState state, BlockView world, BlockPos pos) { return 0; }

    @Override public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        var shape = getCollisionShape(state,world,pos,context);
        // Void sections can be removed with the matching item or debug stick.
        // Leave the opening targetable through both faces of a recessed door.
        if (!shape.isEmpty() || !(context.isHolding(asItem()) || context.isHolding(Items.DEBUG_STICK))) return shape;
        return depth(state) == 8 ? VoxelShapes.fullCube() : box(state.get(FACING),0,0,0,64,64,8 * depth(state));
    }

    static VoxelShape box(Direction front, double x1, double y1, double z1, double x2, double y2, double z2) {
        return switch (front) {
            case NORTH -> VoxelShapes.cuboid(1-x2/64, y1/64, 1-z2/64, 1-x1/64, y2/64, 1-z1/64);
            case SOUTH -> VoxelShapes.cuboid(x1/64, y1/64, z1/64, x2/64, y2/64, z2/64);
            case WEST -> VoxelShapes.cuboid(1-z2/64, y1/64, x1/64, 1-z1/64, y2/64, x2/64);
            case EAST -> VoxelShapes.cuboid(z1/64, y1/64, 1-x2/64, z2/64, y2/64, 1-x1/64);
            default -> throw new IllegalArgumentException();
        };
    }
}
