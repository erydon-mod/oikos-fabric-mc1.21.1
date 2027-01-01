package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.block.piston.PistonBehavior;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.ActionResult;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import net.minecraft.world.WorldEvents;

import java.util.function.Function;

import static net.minecraft.block.enums.DoubleBlockHalf.LOWER;
import static net.minecraft.block.enums.DoubleBlockHalf.UPPER;

/** Decorative chairs. Both woods share the same rotated and translated shapes. */
public final class ChairBlock extends FurnitureBlock {
    public static final EnumProperty<DoubleBlockHalf> HALF = Properties.DOUBLE_BLOCK_HALF;
    public static final BooleanProperty TUCKED = BooleanProperty.of("tucked");

    enum Design {
        KLISMOS("klismos", 1.5, 1.5, 1.125, 26, ChairBlock::klismos),
        THRONOS("thronos", 1.5, 1.5, 1.4375, 5, ChairBlock::thronos),
        GEORGIAN("georgian", 1.5, 1.5, 1.5, 26, ChairBlock::georgian),
        GOTHIC("gothic", 1.5, 1.5, 1.5, 26, ChairBlock::gothic),
        SHELL("shell", .875, 1, 1, 26, ChairBlock::shell);

        private final String id;
        private final float travel;
        private final VoxelShape[][] shapes = new VoxelShape[2][4];
        private final VoxelShape[][] tucked = new VoxelShape[2][4];

        Design(String id, double width, double height, double depth, int travel, Function<Profile, VoxelShape> profile) {
            this.id = id;
            this.travel = travel / 64f;
            for (DoubleBlockHalf half : DoubleBlockHalf.values()) {
                for (Direction front : Direction.Type.HORIZONTAL) {
                    var shape = profile.apply(new Profile(front, width, height, depth, half == UPPER ? 64 : 0));
                    shapes[half.ordinal()][front.getHorizontal()] = shape;
                    tucked[half.ordinal()][front.getHorizontal()] =
                            shape.offset(front.getOffsetX() * this.travel, 0, front.getOffsetZ() * this.travel);
                }
            }
        }
    }

    private static VoxelShape klismos(Profile p) {
        VoxelShape shape = VoxelShapes.union(
                p.part(14, 24.9375, 10.5, 50, 30, 46),
                p.part(14, 51, 47, 50, 61, 59),
                p.part(24, 61, 54, 40, 64, 59));
        for (int x : new int[]{14, 44}) {
            // Approximate each swept leg in two steps, with the back posts above.
            shape = VoxelShapes.union(shape,
                    p.part(x, 0, 4, x + 6, 10, 13),
                    p.part(x, 10, 9, x + 6, 25, 16),
                    p.part(x, 0, 46, x + 6, 10, 55),
                    p.part(x, 10, 41, x + 6, 25, 50),
                    p.part(x, 30, 40.5, x + 6, 51, 52));
        }
        return shape;
    }

    private static VoxelShape thronos(Profile p) {
        // Broad seat, carved fan, upper rail and stepped cornice.
        VoxelShape shape = VoxelShapes.union(
                p.part(12, 22, 13.5, 52, 30, 50.5),
                p.part(19, 31, 45, 45, 36, 50),
                p.part(21, 36, 45, 43, 42, 50),
                p.part(18, 42, 46, 46, 49, 51),
                p.part(16, 49, 47, 48, 57, 52),
                p.part(11, 57, 47, 53, 60.5, 53.5));
        for (int x : new int[]{12, 46}) {
            shape = VoxelShapes.union(shape,
                    p.part(x, 0, 13.5, x + 6, 22, 19.5),
                    p.part(x, 0, 44.5, x + 6, 22, 50.5),
                    p.part(x, 30, 16, x + 6, 39, 21),
                    p.part(x, 38, 13.5, x + 6, 43, 49),
                    p.part(x, 30, 45, x + 6, 57, 52),
                    p.part(x + 1, 60.5, 48, x + 5, 64, 53));
        }
        return shape;
    }

    private static VoxelShape georgian(Profile p) {
        // Leave an opening through the vase splat below the crest.
        VoxelShape shape = VoxelShapes.union(
                p.part(14, 21.5, 13, 50, 30, 45),
                p.part(25.5, 30, 41, 38.5, 40, 46),
                p.part(24, 40, 43, 30, 49, 48),
                p.part(34, 40, 43, 40, 49, 48),
                p.part(25, 49, 45, 39, 57, 50),
                p.part(14, 56, 45, 50, 62, 51),
                p.part(26, 62, 46, 38, 64, 51));
        for (int x : new int[]{14, 44}) {
            shape = VoxelShapes.union(shape,
                    p.part(x, 0, 11, x + 6, 23, 18),
                    p.part(x, 0, 43, x + 6, 13, 50),
                    p.part(x, 13, 41, x + 6, 23, 46),
                    p.part(x, 30, 41, x + 6, 43, 47),
                    p.part(x, 43, 43, x + 6, 57, 49));
        }
        return shape;
    }

    private static VoxelShape gothic(Profile p) {
        // The side and rear stretchers connect the feet. The two lancets
        // have a narrow centre mullion beneath the pointed back.
        VoxelShape shape = VoxelShapes.union(
                p.part(14, 22, 12.5, 50, 30, 45.5),
                p.part(17, 3, 42, 47, 5.5, 44),
                p.part(17, 31, 41, 47, 34.5, 45),
                p.part(30.5, 34, 42, 33.5, 42, 46),
                p.part(16, 41, 42, 48, 50, 48),
                p.part(19, 50, 44, 29.5, 55, 49),
                p.part(34.5, 50, 44, 45, 55, 49),
                p.part(21, 55, 44, 43, 59, 49.5),
                p.part(24, 59, 45, 40, 61, 49.5),
                p.part(27, 61, 45, 37, 64, 49.5));
        for (int x : new int[]{15, 44}) {
            shape = VoxelShapes.union(shape,
                    p.part(x, 0, 13.5, x + 5, 23, 18),
                    p.part(x, 0, 41, x + 5, 23, 45),
                    p.part(x + 1, 3, 17, x + 4, 5.5, 42),
                    p.part(x, 30, 41, x + 5, 47, 47));
        }
        return shape;
    }

    private static VoxelShape shell(Profile p) {
        // The dished seat slopes down to the spine. Leave clear air either
        // side of it up to the lower edge of the reclined back.
        VoxelShape shape = VoxelShapes.union(
                p.part(6, 37, 1, 58, 43, 10),
                p.part(1, 36, 10, 63, 43, 17),
                p.part(1, 36, 17, 63, 41, 26),
                p.part(1, 35, 26, 63, 40, 42),
                p.part(8, 35, 42, 56, 40, 48.5),
                p.part(26, 32, 14, 38, 37, 48),
                p.part(26, 34, 46, 38, 43, 55),
                p.part(26, 42, 51, 38, 64, 61),
                p.part(5, 49, 43, 59, 59, 56),
                p.part(3, 59, 43, 61, 73, 62),
                p.part(8, 73, 50, 56, 79, 63),
                p.part(10, 32, 9, 54, 38, 19),
                p.part(10, 29.5, 31, 54, 37, 42));
        for (int x : new int[]{3, 53}) {
            int knee = x == 3 ? 7 : 48;
            shape = VoxelShapes.union(shape,
                    p.part(x, 0, 1, x + 8, 16, 13),
                    p.part(knee, 16, 6, knee + 9, 35, 18),
                    p.part(x, 0, 41, x + 8, 16, 58),
                    p.part(knee, 16, 32, knee + 9, 34, 49));
        }
        return shape;
    }

    // Match the final dimensions in tools/chairs before splitting and rotating.
    private record Profile(Direction front, double width, double height, double depth, int bottom) {
        VoxelShape part(double x, double y, double z, double x2, double y2, double z2) {
            y = Math.max(0, y * height - bottom) / 64;
            y2 = Math.min(64, y2 * height - bottom) / 64;
            if (y >= y2) return VoxelShapes.empty();
            x = .5 + (x - 32) * width / 64;
            x2 = .5 + (x2 - 32) * width / 64;
            z = .5 + (z - 32) * depth / 64;
            z2 = .5 + (z2 - 32) * depth / 64;
            return switch (front) {
                case NORTH -> VoxelShapes.cuboid(x, y, z, x2, y2, z2);
                case EAST -> VoxelShapes.cuboid(1 - z2, y, x, 1 - z, y2, x2);
                case SOUTH -> VoxelShapes.cuboid(1 - x2, y, 1 - z2, 1 - x, y2, 1 - z);
                case WEST -> VoxelShapes.cuboid(z, y, 1 - x2, z2, y2, 1 - x);
                default -> throw new IllegalArgumentException("Chairs face horizontally");
            };
        }
    }

    private final String wood;
    private final Design design;

    ChairBlock(Settings settings, String wood, Design design) {
        super(settings.nonOpaque().dynamicBounds().pistonBehavior(PistonBehavior.DESTROY));
        this.wood = wood;
        this.design = design;
        setDefaultState(getDefaultState().with(FACING, Direction.NORTH).with(HALF, LOWER).with(TUCKED, false));
    }

    public String wood() {
        return wood;
    }

    public String design() {
        return design.id;
    }

    public String path() {
        return wood + "_" + design.id + "_chair";
    }

    public static float travel(BlockState state) {
        return state != null && state.getBlock() instanceof ChairBlock chair && state.get(TUCKED)
                ? chair.design.travel : 0;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, HALF, TUCKED);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext context) {
        World world = context.getWorld();
        BlockPos above = context.getBlockPos().up();
        BlockState lower = placement(world, context.getBlockPos(), context.getHorizontalPlayerFacing(),
                context.canReplaceExisting() ? Direction.UP : context.getSide());
        var front = lower.get(FACING);
        var desk = world.getBlockState(context.getBlockPos().offset(front));
        if (facesDresser(desk, front) && !canTuck(world, context.getBlockPos(), lower)) return null;
        return BedroomItem.canExtend(context, above, lower.with(HALF, UPPER)) ? lower : null;
    }

    BlockState placement(BlockView world, BlockPos pos, Direction playerFacing, Direction clickedSide) {
        if (clickedSide.getAxis().isHorizontal()) {
            var front = clickedSide.getOpposite();
            var table = world.getBlockState(pos.offset(front));
            if (table.getBlock() instanceof TableBlock || facesDresser(table, front)) {
                return getDefaultState().with(FACING, front);
            }
        }
        return getDefaultState().with(FACING, playerFacing.getOpposite());
    }

    @Override
    public void onPlaced(World world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        world.setBlockState(pos.up(), state.with(HALF, UPPER), Block.NOTIFY_ALL);
    }

    @Override
    public BlockState getStateForNeighborUpdate(BlockState state, Direction side, BlockState neighbor,
                                                WorldAccess world, BlockPos pos, BlockPos neighborPos) {
        var half = state.get(HALF);
        var front = state.get(FACING);
        if (half == LOWER && side == front && !TableBlock.isFull(neighbor) && !facesDresser(neighbor, front)) {
            return state.with(TUCKED, false);
        }
        if (state.get(TUCKED) && side.getAxis().isHorizontal() && side.getAxis() != front.getAxis()
                && !neighbor.isAir() && world != null) {
            var seat = half == LOWER ? pos : pos.down();
            var table = world.getBlockState(seat.offset(front));
            if (facesDresser(table, front) && side == towardsCentre(world, seat, front, table)) {
                return state.with(TUCKED, false);
            }
        }
        if (side != (half == LOWER ? Direction.UP : Direction.DOWN)) return state;
        if (!neighbor.isOf(this) || neighbor.get(HALF) == half) return Blocks.AIR.getDefaultState();
        return neighbor.with(HALF, half);
    }

    private static boolean facesDresser(BlockState table, Direction front) {
        return table.getBlock() instanceof DressingTableBlock && table.get(FACING) == front.getOpposite();
    }

    // Only ends share their knee opening with an adjacent cell. Single
    // consoles and all interior bays have a clear, centred opening.
    private static Direction towardsCentre(BlockView world, BlockPos seat, Direction front, BlockState table) {
        return switch (BedroomFurniture.run(world, seat.offset(front), table)) {
            case LEFT -> front.rotateYClockwise();
            case RIGHT -> front.rotateYCounterclockwise();
            default -> null;
        };
    }

    /** Half a block to the chair's right (+) or left (-) centres it over the knee opening.
     * Both the mesh and collision use the same position even with the seat pulled out. */
    public static float lateral(BlockView world, BlockPos pos, BlockState state) {
        if (world == null || pos == null || state == null) return 0;
        var front = state.get(FACING);
        var seat = state.get(HALF) == LOWER ? pos : pos.down();
        var table = world.getBlockState(seat.offset(front));
        if (!facesDresser(table, front)) return 0;
        var side = towardsCentre(world, seat, front, table);
        if (side == null) return 0;
        var next = seat.offset(side);
        if (!world.getBlockState(next).isAir() || !world.getBlockState(next.up()).isAir()) return 0;
        return side == front.rotateYClockwise() ? .5f : -.5f;
    }

    public static boolean canTuck(BlockView world, BlockPos pos, BlockState state) {
        Direction front = state.get(FACING);
        BlockPos table = (state.get(HALF) == LOWER ? pos : pos.down()).offset(front);
        var support = world.getBlockState(table);
        if (facesDresser(support, front)) {
            return towardsCentre(world, table.offset(front.getOpposite()), front, support) == null
                    || lateral(world, pos, state) != 0;
        }
        if (!TableBlock.isFull(support)) return false;
        // The Thronos stops short of the table edge. The other chairs share
        // the table's corners with any seats tucked in from either side.
        return ((ChairBlock) state.getBlock()).design == Design.THRONOS
                || !occupied(world, table, front.rotateYClockwise())
                && !occupied(world, table, front.rotateYCounterclockwise());
    }

    private static boolean occupied(BlockView world, BlockPos table, Direction side) {
        var other = world.getBlockState(table.offset(side));
        return other.getBlock() instanceof ChairBlock chair && chair.design != Design.THRONOS
                && other.get(HALF) == LOWER && other.get(FACING) == side.getOpposite() && other.get(TUCKED);
    }

    @Override
    public void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState oldState, boolean notify) {
        if (world.isClient || !oldState.isOf(this)) return;
        // Vanilla's debug stick skips neighbour updates. Mirror its changes
        // without letting a structural half edit detach the back or seat.
        var half = oldState.get(HALF);
        BlockPos other = half == LOWER ? pos.up() : pos.down();
        BlockState mate = world.getBlockState(other);
        if (!mate.isOf(this) || mate.get(HALF) == half) return;
        int flags = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
        if (state.get(HALF) != half) {
            // A malformed pasted stack can offer a mate in both directions.
            // Restoring each change in that case would recurse forever.
            var next = world.getBlockState(half == LOWER ? pos.down() : pos.up());
            if (!next.isOf(this) || next.get(HALF) == state.get(HALF)) {
                world.setBlockState(pos, oldState, flags);
            }
        } else if (state.get(TUCKED) && !canTuck(world, pos, state)) {
            world.setBlockState(pos, state.with(TUCKED, false), flags);
        } else {
            var aligned = state.with(HALF, mate.get(HALF));
            if (aligned != mate) world.setBlockState(other, aligned, flags);
        }
    }

    @Override
    public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        Hand hand = Hand.MAIN_HAND;
        if (!PrimaryUse.available(state, player, hand)) return ActionResult.PASS;
        if (!state.get(TUCKED) && !canTuck(world, pos, state)) return ActionResult.PASS;
        if (world.isClient) return ActionResult.SUCCESS;
        BlockPos other = state.get(HALF) == LOWER ? pos.up() : pos.down();
        if (player.isSpectator() || !player.canModifyBlocks() || !world.canPlayerModifyAt(player, pos)
                || !world.canPlayerModifyAt(player, other)) return ActionResult.FAIL;
        return world.setBlockState(pos, state.cycle(TUCKED), Block.NOTIFY_ALL)
                ? ActionResult.CONSUME : ActionResult.FAIL;
    }

    @Override
    public BlockState onBreak(World world, BlockPos pos, BlockState state, PlayerEntity player) {
        // Like a door, only the lower half has loot. In creative explicitly
        // remove it without drops before the upper half notifies neighbours.
        if (!world.isClient && player.isCreative() && state.get(HALF) == UPPER) {
            BlockPos below = pos.down();
            BlockState lower = world.getBlockState(below);
            if (lower.isOf(this) && lower.get(HALF) == LOWER) {
                world.setBlockState(below, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL | Block.SKIP_DROPS);
                world.syncWorldEvent(player, WorldEvents.BLOCK_BROKEN, below, Block.getRawIdFromState(lower));
            }
        }
        return super.onBreak(world, pos, state, player);
    }

    @Override
    public BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, BlockMirror mirror) {
        return rotate(state, mirror.getRotation(state.get(FACING)));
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
        var shapes = state.get(TUCKED) ? design.tucked : design.shapes;
        var front = state.get(FACING);
        var shape = shapes[state.get(HALF).ordinal()][front.getHorizontal()];
        float distance = lateral(world, pos, state);
        if (distance == 0) return shape;
        var right = front.rotateYClockwise();
        return shape.offset(right.getOffsetX() * distance, 0, right.getOffsetZ() * distance);
    }
}
