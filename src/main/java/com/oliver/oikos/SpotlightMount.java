package com.oliver.oikos;

import net.minecraft.block.BlockState;
import net.minecraft.block.ConnectingBlock;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.EmptyBlockView;

/** The spotlight owns the air cell below the ceiling. Rise is measured from its top face. */
public final class SpotlightMount {
    private SpotlightMount() {}

    // Dimensions from ERYDON's authored models in sixteenths. A cover's
    // selectable skin is 0.01 thick, but the visible surface ends at 0.06.
    private static final double COVER = (16 - .06) / 16;
    private static final double DECK = 15.5 / 16;
    private static final double PETALS = 14.57972 / 16;

    /** Rendering, positioning and picking share this one bounded support lookup. */
    public static double rise(BlockView world, BlockPos owner) {
        if (world == null || owner == null
                || world instanceof ServerWorld server && !server.getServer().isOnThread()) return 0;
        var pos = owner.up();
        return Math.max(0, rise(world, pos, JoineryBlock.read(world, pos)));
    }

    /** Return -1 for an unsuitable support. Never read neighbouring chunks to resolve a state. */
    public static double rise(BlockState support) {
        return rise(null, null, support);
    }

    static double rise(BlockView world, BlockPos pos, BlockState support) {
        if (support == null || support.isAir()) return -1;
        if (support.getBlock() instanceof CofferedCeilingBlock) return CofferedCeilingBlock.deck(support.get(Properties.LAYERS));
        if (support.getBlock() instanceof PanellingBlock) return veneer(support);
        int depth = LayerSupport.depth(support);
        if (depth != 0) {
            Boolean top = LayerSupport.top(support);
            if (top != null) return top ? (8 - depth) / 8d : 0;
        }

        var id = Registries.BLOCK.getId(support.getBlock());
        if (id.getNamespace().equals("erydon")) {
            String path = id.getPath();
            if (path.startsWith("cover_") && support.contains(Properties.FACING)) {
                return support.get(Properties.FACING) == Direction.UP ? COVER : -1;
            }
            // An ERYDON cornice and cover can share a cell. Its state no longer
            // identifies the cover. Test the centre of its actual selection skin.
            if (path.equals("cornice_assembly")) {
                if (world == null || pos == null
                        || world instanceof ServerWorld server && !server.getServer().isOnThread()) return -1;
                var centre = Vec3d.ofBottomCenter(pos);
                var hit = support.getOutlineShape(world, pos).raycast(centre.add(0, -.1, 0), centre.add(0, 1.1, 0), pos);
                return hit != null && Math.abs(hit.getPos().y - centre.y - 15.99 / 16) < 1e-6 ? COVER : -1;
            }
            if (path.contains("ceiling_coffered_")) return coffer(path, support);
            if (path.endsWith("_layer_multiface") && depth != 0
                    && support.contains(Properties.UP) && support.contains(Properties.DOWN)) {
                return veneer(support);
            }
        }
        if (support.isSideSolidFullSquare(EmptyBlockView.INSTANCE, BlockPos.ORIGIN, Direction.DOWN)) return 0;

        // Top slabs and compatible third-party layers, including nonuniform
        // thicknesses. Reject upright boards and partial overhead shapes.
        if (!support.contains(Properties.SLAB_TYPE) && !support.contains(Properties.LAYERS)
                && support.getBlock().getStateManager().getProperty("layer") == null
                && support.getBlock().getStateManager().getProperty("layers") == null) return -1;
        var shape = support.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
        if (shape.isEmpty()) return -1;
        double y = shape.getMin(Direction.Axis.Y);
        if (y < 0 || y >= 1) return -1;
        var slab = VoxelShapes.cuboid(0, y, 0, 1, 1, 1);
        return VoxelShapes.matchesAnywhere(slab, shape, BooleanBiFunction.NOT_SAME) ? -1 : y;
    }

    /** The ring bridges Byzantine petals. A small central collar reaches the flat panel behind them. */
    public static double backing(double rise) {
        return rise == PETALS ? 15d / 16 - PETALS : 0;
    }

    /** Aiming at an upper veneer from the side can hit its invisible centre post first. */
    public static boolean helper(BlockState state) {
        if (state == null || !state.contains(Properties.UP) || !state.get(Properties.UP)
                || !state.contains(Properties.DOWN) || state.get(Properties.DOWN)) return false;
        int depth = LayerSupport.depth(state);
        if (depth == 0 || depth == 8) return false;
        var id = Registries.BLOCK.getId(state.getBlock());
        return id.getNamespace().equals("erydon") && id.getPath().endsWith("_layer_multiface")
                && veneer(state) > 0;
    }

    private static double coffer(String path, BlockState support) {
        // ERYDON uses the low nibble of "unused" (u00..uff) for straight
        // stems and the high nibble for corners. Both can reach the rim.
        var mask = support.getBlock().getStateManager().getProperty("unused");
        String encoded = mask != null && support.get(mask) instanceof StringIdentifiable value
                ? value.asString() : "u00";
        boolean corner = encoded.length() == 3 && encoded.charAt(1) != '0';
        boolean straight = encoded.length() == 3 && encoded.charAt(2) != '0';
        if (path.contains("ceiling_coffered_modern_") && (straight || corner)) {
            return path.startsWith("ceiling_coffered_") ? 14.5 / 16 : 14d / 16;
        }
        if (path.contains("ceiling_coffered_byzantine_") || path.contains("ceiling_coffered_guilloche_")) {
            // Lowest contact of the 12 cm rim with each rotated moulding.
            if (corner) return 13.5 / 16;
            if (straight) return 13.51656 / 16;
            return PETALS;
        }
        return DECK;
    }

    private static boolean covers(BlockState state, Direction face) {
        if (state.getBlock() instanceof PanellingBlock) return PanellingBlock.covers(state, face);
        var property = ConnectingBlock.FACING_PROPERTIES.get(face);
        return state.contains(property) && state.get(property);
    }

    private static double veneer(BlockState state) {
        // Resolve actual panels so a targeting post cannot hold a light.
        if (covers(state, Direction.DOWN)) return 0;
        int layers = LayerSupport.depth(state);
        if (layers >= 4) {
            boolean north = covers(state, Direction.NORTH), south = covers(state, Direction.SOUTH);
            boolean east = covers(state, Direction.EAST), west = covers(state, Direction.WEST);
            if (north && south || east && west) return 0;
            if (north || south || east || west) return layers == 4 ? -1 : 0;
        }
        return covers(state, Direction.UP) ? (8 - layers) / 8d : -1;
    }
}
