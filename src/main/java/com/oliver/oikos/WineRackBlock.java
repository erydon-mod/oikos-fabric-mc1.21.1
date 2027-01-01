package com.oliver.oikos;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.ActionResult;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.event.GameEvent;

import java.util.ArrayList;

/** Both glazed faces swing together, independently of the recessed lights. */
public final class WineRackBlock extends FurnitureBlock {
    public static final BooleanProperty OPEN = Properties.OPEN;
    public static final BooleanProperty LIT = Properties.LIT;
    private static final VoxelShape NORTH = createCuboidShape(0, 0, 8, 16, 16, 16);
    private static final VoxelShape SOUTH = createCuboidShape(0, 0, 0, 16, 16, 8);
    private static final VoxelShape EAST = createCuboidShape(0, 0, 0, 8, 16, 16);
    private static final VoxelShape WEST = createCuboidShape(8, 0, 0, 16, 16, 16);

    WineRackBlock(Settings settings) {
        super(settings.nonOpaque().luminance(state -> state.get(LIT) ? 12 : 0));
        setDefaultState(getDefaultState().with(FACING, Direction.NORTH).with(OPEN, false).with(LIT, false));
    }

    @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, OPEN, LIT);
    }

    @Override public BlockState getPlacementState(ItemPlacementContext context) {
        return placement(context.getWorld(), context.getBlockPos(), context.getSide(),
                context.getHorizontalPlayerFacing().getOpposite());
    }

    public static boolean matches(BlockState rack, BlockState neighbour) {
        return rack != null && rack.getBlock() instanceof WineRackBlock && neighbour != null
                && neighbour.isOf(rack.getBlock()) && rack.get(FACING) == neighbour.get(FACING);
    }

    private static Direction[] edges(Direction front) {
        var side = front.rotateYClockwise();
        return new Direction[]{Direction.DOWN, Direction.UP, side, side.getOpposite()};
    }

    BlockState placement(BlockView world, BlockPos pos, Direction side, Direction front) {
        // Extending a side or a column works even when standing behind it.
        var support = JoineryBlock.read(world, pos.offset(side.getOpposite()));
        if (support != null && support.isOf(this) && support.get(FACING).getAxis() != side.getAxis()) {
            return support;
        }
        var state = getDefaultState().with(FACING, front);
        for (var edge : edges(front)) {
            var neighbour = JoineryBlock.read(world, pos.offset(edge));
            if (matches(state, neighbour)) return neighbour;
        }
        return state;
    }

    static boolean interaction(BlockState state, BlockHitResult hit, Hand hand, boolean sneaking,
                               ItemStack main, ItemStack off) {
        if (hand != Hand.MAIN_HAND || sneaking || PrimaryUse.reserved(main) || PrimaryUse.reserved(off))
            return false;
        var front = state.get(FACING);
        if (hit.getSide().getAxis() == front.getAxis()) return true;
        var rack = state.getBlock().asItem();
        if (!main.isOf(rack) && !off.isOf(rack)) return true;
        // Reserve the case ends and top/bottom for extending a run. The
        // glass itself faces sideways when open and still closes on click.
        if (!state.get(OPEN)) return false;
        var p = hit.getPos();
        var pos = hit.getBlockPos();
        double depth = (p.x-pos.getX()-.5)*front.getOffsetX() + (p.z-pos.getZ()-.5)*front.getOffsetZ();
        return depth > 0 || depth < -.5;
    }

    @Override public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        Hand hand = Hand.MAIN_HAND;
        if (!interaction(state, hit, hand, player.isSneaking(), player.getMainHandStack(), player.getOffHandStack()))
            return ActionResult.PASS;
        if (player.isSpectator() || !player.canModifyBlocks()) return ActionResult.FAIL;
        if (world.isClient) return ActionResult.SUCCESS;
        var next = state.cycle(OPEN);
        if (!edit(new BookshelfDoorBlock.ServerPanel(world, player, true), pos, next)) return ActionResult.FAIL;
        boolean opening = next.get(OPEN);
        world.playSound(null, pos, opening ? SoundEvents.BLOCK_BARREL_OPEN : SoundEvents.BLOCK_BARREL_CLOSE,
                SoundCategory.BLOCKS, .5f, 1f);
        world.emitGameEvent(player, opening ? GameEvent.BLOCK_OPEN : GameEvent.BLOCK_CLOSE, pos);
        return ActionResult.CONSUME;
    }

    private record Cell(BlockPos pos, BlockState before) {
        BlockState target(Direction turn, BooleanProperty property, BlockState next) {
            return turn == null ? before.with(property, next.get(property)) : before.with(FACING, turn);
        }
    }

    boolean edit(BookshelfDoorBlock.PanelAccess world, BlockPos seed, BlockState next) {
        if (!next.isOf(this) || !world.inBounds(seed) || !world.loaded(seed)) return false;
        var start = world.state(seed);
        if (!start.isOf(this)) return false;
        var front = start.get(FACING);
        var plane = edges(front);
        var cells = new ArrayList<Cell>();
        var seen = new LongOpenHashSet();
        cells.add(new Cell(seed.toImmutable(), start));
        seen.add(seed.asLong());
        var probe = new BlockPos.Mutable();
        boolean wide = false;
        // An unloaded edge could conceal more of this run. Preflight the whole
        // wall, including any pasted sections whose panes are out of step.
        for (int i = 0; i < cells.size(); i++) {
            var cell = cells.get(i);
            if (!world.mayModify(cell.pos)) return false;
            for (var edge : plane) {
                probe.set(cell.pos, edge);
                if (!world.inBounds(probe) || !seen.add(probe.asLong())) continue;
                if (!world.loaded(probe)) return false;
                var other = world.state(probe);
                if (!matches(start, other)) continue;
                wide |= edge.getAxis().isHorizontal();
                cells.add(new Cell(probe.toImmutable(), other));
            }
        }
        // The stick can turn a column, but a wide run must stay in its plane.
        Direction turn = null;
        if (next.get(FACING) != front) {
            turn = wide ? front.getOpposite() : next.get(FACING);
            var box = shape(turn).getBoundingBox();
            for (var cell : cells) if (world.occupied(box.offset(cell.pos))) return false;
        }
        // The debug stick may change the lights while a pasted section has its
        // doors in a different position. Synchronise only the edited property.
        var property = start.get(LIT) != next.get(LIT) ? LIT : OPEN;
        for (int i = 0; i < cells.size(); i++) {
            var cell = cells.get(i);
            var target = cell.target(turn, property, next);
            if (world.loaded(cell.pos) && world.state(cell.pos) == cell.before
                    && (target == cell.before || world.set(cell.pos, target))) continue;
            // Restore only our writes if another update refused or replaced a cell.
            for (int j = i - 1; j >= 0; j--) {
                var old = cells.get(j);
                var written = old.target(turn, property, next);
                if (written != old.before && world.loaded(old.pos) && world.state(old.pos) == written)
                    world.set(old.pos, old.before);
            }
            return false;
        }
        return true;
    }

    @Override public BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override public BlockState mirror(BlockState state, BlockMirror mirror) {
        return rotate(state, mirror.getRotation(state.get(FACING)));
    }

    @Override public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos,
                                                ShapeContext context) {
        var front = state.get(FACING);
        if (!state.get(OPEN)) return shape(front);
        int mask = 0;
        if (world != null && pos != null) {
            var left = front.rotateYClockwise();
            if (matches(state, JoineryBlock.read(world, pos.offset(left)))) mask |= 1;
            if (matches(state, JoineryBlock.read(world, pos.offset(left.getOpposite())))) mask |= 2;
            if (matches(state, JoineryBlock.read(world, pos.down()))) mask |= 4;
            if (matches(state, JoineryBlock.read(world, pos.up()))) mask |= 8;
        }
        return OpenOutlines.SHAPES[front.getHorizontal()][mask];
    }

    // Only picking follows the glass. Collision, camera and support checks
    // keep the fixed half-block case and never need neighbouring states.
    @Override public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos,
                                                  ShapeContext context) {
        return shape(state.get(FACING));
    }

    private static final class OpenOutlines {
        static final VoxelShape[][] SHAPES = new VoxelShape[4][16];

        static {
            for (var front : Direction.Type.HORIZONTAL) for (int mask=0; mask<16; mask++) {
                var left = front.rotateYClockwise();
                double y = ((mask & 4) == 0 ? 6 : .75)/64;
                double top = 1 - ((mask & 8) == 0 ? 2.4 : .75)/64;
                var outline = shape(front);
                for (int i=0; i<4; i++) {
                    // Same front-view hinge order as tools/wine/glazing.cjs.
                    boolean right = (i & 1) != 0, rear = (i & 2) != 0;
                    double reach = .5 - ((mask & (right ? 2 : 1)) == 0 ? 2.4 : .75)/64;
                    var side = right ? left.getOpposite() : left;
                    var hinge = new Vec3d(.5,y,.5).offset(side,reach).offset(front,rear ? -.5 : 0);
                    var end = hinge.offset(side,-1./64).offset(front,rear ? -reach : reach).add(0,top-y,0);
                    outline = VoxelShapes.union(outline, VoxelShapes.cuboid(new Box(hinge,end)));
                }
                SHAPES[front.getHorizontal()][mask] = outline;
            }
        }
    }

    private static VoxelShape shape(Direction facing) {
        return switch (facing) {
            case NORTH -> NORTH;
            case SOUTH -> SOUTH;
            case EAST -> EAST;
            case WEST -> WEST;
            default -> throw new IllegalArgumentException("Rack must face horizontally");
        };
    }

    @Override public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        return VoxelShapes.empty();
    }

    @Override public boolean isTransparent(BlockState state, BlockView world, BlockPos pos) {
        return true;
    }

    @Override public int getOpacity(BlockState state, BlockView world, BlockPos pos) {
        return 0;
    }
}
