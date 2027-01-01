package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.enums.DoorHinge;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;

/** ERYDON French Georgian casement with a fixed fanlight, optional sill and moving bottom rails. */
public final class WindowFrenchGeorgianBlock extends WindowBlock {
    public static final EnumProperty<DoorHinge> HINGE = Properties.DOOR_HINGE;
    public static final EnumProperty<Corner> CORNER = EnumProperty.of("corner", Corner.class);

    public WindowFrenchGeorgianBlock(Settings settings, String wood) {
        super(settings, wood, "georgian");
        setDefaultState(getDefaultState().with(HINGE, DoorHinge.LEFT).with(CORNER, Corner.NONE));
    }

    @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        super.appendProperties(builder);
        builder.add(HINGE, CORNER);
    }

    @Override BlockState turn(BlockState state, boolean right) {
        return state.with(CORNER, right ? Corner.RIGHT : Corner.LEFT);
    }

    @Override BlockState hinged(BlockState state, BlockState source, boolean left) {
        var hinge = left ? DoorHinge.LEFT : DoorHinge.RIGHT;
        return state.with(HINGE, source == null ? hinge : source.get(HINGE));
    }

    @Override public BlockState mirror(BlockState state, BlockMirror mirror) {
        if (mirror == BlockMirror.NONE) return state;
        Corner corner = switch (state.get(CORNER)) {
            case LEFT -> Corner.RIGHT;
            case RIGHT -> Corner.LEFT;
            default -> Corner.NONE;
        };
        return state.with(FACING, mirror.apply(state.get(FACING))).cycle(HINGE).with(CORNER, corner);
    }

    public enum Piece implements StringIdentifiable {
        UPPER_SINGLE("upper_single"),
        LOWER_SINGLE("lower_single"),
        UPPER_MULTI_LH("upper_multi_lh"),
        UPPER_MULTI_MID("upper_multi_mid"),
        UPPER_MULTI_RH("upper_multi_rh"),
        LOWER_MULTI_LH("lower_multi_lh"),
        LOWER_MULTI_MID("lower_multi_mid"),
        LOWER_MULTI_RH("lower_multi_rh");
        private final String id;
        Piece(String id) { this.id = id; }
        @Override public String asString() { return id; }

        public Piece single() {
            return switch (this) {
                case UPPER_SINGLE, UPPER_MULTI_LH, UPPER_MULTI_MID, UPPER_MULTI_RH -> UPPER_SINGLE;
                case LOWER_SINGLE, LOWER_MULTI_LH, LOWER_MULTI_MID, LOWER_MULTI_RH -> LOWER_SINGLE;
            };
        }
    }

    public enum Corner implements StringIdentifiable {
        NONE("none"), LEFT("left"), RIGHT("right");

        private final String id;

        Corner(String id) { this.id = id; }

        @Override public String asString() { return id; }

        public Direction secondaryFacing(Direction primary) {
            return switch (this) {
                case LEFT -> primary.rotateYCounterclockwise();
                case RIGHT -> primary.rotateYClockwise();
                case NONE -> null;
            };
        }

        public Piece pieceFor(Piece primaryPiece, boolean open) {
            boolean upper = primaryPiece.single() == Piece.UPPER_SINGLE;
            boolean left = (this == LEFT) != open;
            if (upper) return left ? Piece.UPPER_MULTI_LH : Piece.UPPER_MULTI_RH;
            return left ? Piece.LOWER_MULTI_LH : Piece.LOWER_MULTI_RH;
        }
    }

    public record Layout(Piece piece, boolean bottom) {}
    private static final Layout[] LAYOUTS = new Layout[16];
    static {
        for (Piece piece : Piece.values()) {
            LAYOUTS[2 * piece.ordinal()] = new Layout(piece, false);
            LAYOUTS[2 * piece.ordinal() + 1] = new Layout(piece, true);
        }
    }

    public static Layout layout(Piece piece, boolean bottom) {
        return LAYOUTS[2 * piece.ordinal() + (bottom ? 1 : 0)];
    }

    public static Layout layout(BlockState state, BlockView world, BlockPos pos) {
        return resolve(state, world, pos, true);
    }

    public static Layout renderLayout(BlockState state, BlockView world, BlockPos pos) {
        // Straight closed windows always have a single-width head, regardless of the run.
        return resolve(state, world, pos, state.get(OPEN) || state.get(CORNER) != Corner.NONE);
    }

    private static Layout resolve(BlockState state, BlockView world, BlockPos pos, boolean sides) {
        if (world == null || pos == null) return layout(Piece.UPPER_SINGLE, true);
        Block block = state.getBlock();
        Direction face = state.get(FACING);
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        var probe = PROBE.get();
        boolean top = !matches(read(world, probe.set(x, y + 1, z)), block, face);
        boolean bottom = !matches(read(world, probe.set(x, y - 1, z)), block, face);
        if (!sides) return layout(top ? Piece.UPPER_SINGLE : Piece.LOWER_SINGLE, bottom);
        Direction right = face.rotateYClockwise();
        int dx = right.getOffsetX(), dz = right.getOffsetZ();
        boolean left = matches(read(world, probe.set(x - dx, y, z - dz)), block, face);
        boolean next = matches(read(world, probe.set(x + dx, y, z + dz)), block, face);
        return layout(rowPiece(top, left, next), bottom);
    }

    private static Piece rowPiece(boolean top, boolean left, boolean right) {
        if (!left && !right) return top ? Piece.UPPER_SINGLE : Piece.LOWER_SINGLE;
        if (!left) return top ? Piece.UPPER_MULTI_RH : Piece.LOWER_MULTI_RH;
        if (!right) return top ? Piece.UPPER_MULTI_LH : Piece.LOWER_MULTI_LH;
        return top ? Piece.UPPER_MULTI_MID : Piece.LOWER_MULTI_MID;
    }

    public static Piece cornerPiece(BlockState state, Layout layout) {
        return state.get(CORNER).pieceFor(layout.piece(), state.get(OPEN));
    }

    /** Closed tops stay one wide; open pieces retain the cluster's outer-edge placement. */
    public static Piece primaryPiece(BlockState state, Layout layout) {
        Piece saved = layout.piece();
        return state.get(CORNER) == Corner.NONE && !state.get(OPEN) ? saved.single() : saved;
    }

    public static boolean hasSill(BlockState state, Layout row) {
        return row.bottom() && state.get(SILL_SIDE) != SillSide.NONE;
    }

    // Share these across woods, glazing options and repeated rows. Coordinates
    // in the north-authored silhouettes below are in sixteenths of a block.
    private static final VoxelShape[][] FRAMES = new VoxelShape[3][];
    private static final VoxelShape[][] OPEN_CORNERS = new VoxelShape[8][];
    private static final VoxelShape[][] SASHES = new VoxelShape[8 * 2 * 2][];

    private static VoxelShape[] rotations(VoxelShape north) {
        var result = new VoxelShape[4];
        result[0] = north;
        for (int i = 1; i < 4; i++) result[i] = turn(result[i - 1]);
        return result;
    }

    private static int sashIndex(Piece piece, DoorHinge hinge, boolean sill) {
        return (piece.ordinal() * 2 + hinge.ordinal()) * 2 + (sill ? 1 : 0);
    }

    private static int cornerIndex(Corner corner, boolean upper, boolean sill) {
        return (corner == Corner.RIGHT ? 4 : 0) + (upper ? 2 : 0) + (sill ? 1 : 0);
    }

    static {
        var frame = createCuboidShape(0, 0, 0, 16, 16, FRAME_DEPTH_PIXELS);
        var sill = createCuboidShape(0, 0, 0, 16, 1.5, FRAME_DEPTH_PIXELS);
        var heads = rotations(createCuboidShape(0, 4.852, 0, 16, 16, FRAME_DEPTH_PIXELS));
        var sills = rotations(sill);
        FRAMES[Corner.NONE.ordinal()] = rotations(frame);
        for (var corner : new Corner[]{Corner.LEFT, Corner.RIGHT}) {
            int arm = corner == Corner.RIGHT ? 1 : 3;
            var post = corner == Corner.RIGHT ? createCuboidShape(12, 0, 0, 16, 16, 4)
                    : createCuboidShape(0, 0, 0, 4, 16, 4);
            FRAMES[corner.ordinal()] = rotations(VoxelShapes.union(frame, FRAMES[0][arm]));
            var twoSills = VoxelShapes.union(sill, sills[arm]);
            var twoHeads = VoxelShapes.union(heads[0], heads[arm]);
            for (boolean upper : new boolean[]{false, true}) {
                var shape = upper ? VoxelShapes.union(post, twoHeads) : post;
                OPEN_CORNERS[cornerIndex(corner, upper, false)] = rotations(shape);
                OPEN_CORNERS[cornerIndex(corner, upper, true)] = rotations(VoxelShapes.union(shape, twoSills));
            }
        }
        for (var piece : Piece.values()) for (var hinge : DoorHinge.values()) {
            boolean single = piece == piece.single();
            boolean left = single ? hinge == DoorHinge.LEFT : piece == Piece.LOWER_MULTI_LH || piece == Piece.UPPER_MULTI_LH;
            var shape = sash(heads[0], piece, single, left);
            int i = sashIndex(piece, hinge, false);
            SASHES[i] = rotations(shape);
            SASHES[i + 1] = rotations(VoxelShapes.union(shape, sill));
        }
    }

    private static VoxelShape sash(VoxelShape head, Piece piece, boolean single, boolean left) {
        if (piece == Piece.LOWER_MULTI_MID) return VoxelShapes.empty();
        if (piece == Piece.UPPER_MULTI_MID) return head;
        boolean upper = piece.single() == Piece.UPPER_SINGLE;
        double x = left ? 13 : 0;
        var leaf = createCuboidShape(x, 0, 0, x + 3, upper ? 5.852 : 16, 16);
        if (single) {
            double jamb = left ? 0 : 14.5;
            leaf = VoxelShapes.union(leaf, createCuboidShape(jamb, 0, 0, jamb + 1.5, 16, FRAME_DEPTH_PIXELS));
        }
        return upper ? VoxelShapes.union(leaf, head) : leaf;
    }

    @Override public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        if (!state.get(OPEN)) return getCullingShape(state, world, pos);
        var corner = state.get(CORNER);
        var row = resolve(state, world, pos, corner == Corner.NONE);
        var sill = hasSill(state, row);
        if (corner != Corner.NONE) {
            boolean upper = row.piece().single() == Piece.UPPER_SINGLE;
            return OPEN_CORNERS[cornerIndex(corner, upper, sill)][rotation(state)];
        }
        return SASHES[sashIndex(row.piece(), state.get(HINGE), sill)][rotation(state)];
    }

    @Override public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        var shape = getCollisionShape(state, world, pos, context);
        // An empty opening remains selectable for closing the run.
        return shape.isEmpty() ? getCullingShape(state, world, pos) : shape;
    }

    @Override public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        return FRAMES[state.get(CORNER).ordinal()][rotation(state)];
    }
}
