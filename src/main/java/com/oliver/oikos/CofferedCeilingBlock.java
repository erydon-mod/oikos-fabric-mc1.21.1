package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LanternBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.item.Item.TooltipContext;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** A carved soffit with a solid deck. Oikos fittings seat directly against the deck. */
public final class CofferedCeilingBlock extends Block {
    public static final double RECESS = 3 / 16.0;
    public static final IntProperty LAYERS = Properties.LAYERS;

    public enum Mount {
        NONE(""), FLUSH("_flush"), PENDANT("_pendant");

        public final String suffix;
        Mount(String suffix) { this.suffix = suffix; }
    }

    private static final VoxelShape[][] SHAPES = new VoxelShape[8][];
    // Expose only the mounting faces on a thin bay. A torch or switch
    // needs a full wall, while a chain needs a seat before it is placed.
    private static final VoxelShape SUPPORT = VoxelShapes.union(createCuboidShape(0, 0, 0, 16, 1, 16),
            createCuboidShape(0, 15, 0, 16, 16, 16));
    static {
        for (int n = 1; n <= 8; n++) SHAPES[n - 1] = profiles(n);
    }
    private final String wood, style;

    public CofferedCeilingBlock(Settings settings, String wood, String style) {
        super(settings.dynamicBounds());
        this.wood = wood;
        this.style = style;
        // The old palette had a name and no properties. A missing layer count
        // must decode to a full ceiling. Only item placement starts at one.
        setDefaultState(getDefaultState().with(LAYERS, 8));
    }

    public String wood() { return wood; }
    public String style() { return style; }
    public String path() { return wood + "_" + style + "_coffered_ceiling"; }

    @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(LAYERS);
    }

    @Override public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> lines, TooltipType type) {
        lines.add(Text.translatable("oikos.coffer.layers"));
    }

    @Nullable BlockState placement(BlockState current, Direction side, ItemStack held, boolean direct, boolean sneak) {
        if (!current.isOf(this)) return getDefaultState().with(LAYERS, 1);
        if (sneak || !direct || side != Direction.DOWN || !held.isOf(asItem())) return null;
        int layers = current.get(LAYERS);
        return layers < 8 ? current.with(LAYERS, layers + 1) : null;
    }

    private @Nullable BlockState placement(BlockState state, ItemPlacementContext context) {
        return placement(state, context.getSide(), context.getStack(), context.canReplaceExisting(),
                context.shouldCancelInteraction());
    }

    @Override public boolean canReplace(BlockState state, ItemPlacementContext context) {
        return placement(state, context) != null;
    }

    @Override public @Nullable BlockState getPlacementState(ItemPlacementContext context) {
        return placement(context.getWorld().getBlockState(context.getBlockPos()), context);
    }

    public static double rim(int layers) { return 1 - layers / 8.0; }

    // Retain the three-pixel carving wherever it fits. A single layer has
    // one pixel of relief and a one-pixel deck above it.
    public static double deck(int layers) { return rim(layers) + (layers == 1 ? 1 / 16.0 : RECESS); }

    public static Mount mount(BlockState below) {
        if (below == null || below.isAir()) return Mount.NONE;
        // Oikos fittings bring their own rose up to the deck. Only fixed-height
        // external models need a timber seat to avoid hanging in mid-air.
        if (below.getBlock() instanceof PictureLightBlock) return Mount.NONE;
        if (below.isOf(Blocks.CHAIN) && below.get(Properties.AXIS) == Direction.Axis.Y
                || below.getBlock() instanceof LanternBlock && below.get(Properties.HANGING)) return Mount.PENDANT;
        var id = Registries.BLOCK.getId(below.getBlock());
        if (id.getNamespace().equals("erydon") && id.getPath().endsWith("_light_pendant")) return Mount.FLUSH;
        if (id.getNamespace().equals("daedalon")) {
            if (id.getPath().equals("lantern_chain")) return Mount.PENDANT;
            var prop = below.getBlock().getStateManager().getProperty("mount");
            if (id.getPath().endsWith("_lantern") && prop != null
                    && below.get(prop) instanceof StringIdentifiable value && value.asString().equals("hanging"))
                return Mount.PENDANT;
        }
        return Mount.NONE;
    }

    private static VoxelShape[] profiles(int layers) {
        double bottom = 16 * rim(layers), top = 16 * deck(layers);
        VoxelShape frame = createCuboidShape(0, top, 0, 16, 16, 16);
        for (int y = 0; y < 3; y++) {
            double w = 1.5 + .5*y;
            double lower = bottom + (top - bottom) * y / 3, upper = bottom + (top - bottom) * (y + 1) / 3;
            frame = VoxelShapes.union(frame,
                    createCuboidShape(0,lower,0,16,upper,w), createCuboidShape(0,lower,16-w,16,upper,16),
                    createCuboidShape(0,lower,w,w,upper,16-w), createCuboidShape(16-w,lower,w,16,upper,16-w));
        }
        VoxelShape[] profiles = new VoxelShape[Mount.values().length];
        profiles[Mount.NONE.ordinal()] = frame;
        profiles[Mount.FLUSH.ordinal()] = boss(frame, 4.5, top);
        profiles[Mount.PENDANT.ordinal()] = boss(frame, 2.25, top);
        return profiles;
    }

    private static VoxelShape boss(VoxelShape frame, double r, double top) {
        double t = r * .52;
        return VoxelShapes.union(frame, createCuboidShape(8-r, 0, 8-t, 8+r, top, 8+t),
                createCuboidShape(8-t, 0, 8-r, 8+t, top, 8+r),
                createCuboidShape(8-.8*r, 0, 8-.8*r, 8+.8*r, top, 8+.8*r));
    }

    @Override
    public boolean isTransparent(BlockState state, BlockView world, BlockPos pos) {
        return state.getFluidState().isEmpty();
    }

    @Override
    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return SHAPES[state.get(LAYERS)-1][mount(world.getBlockState(pos.down())).ordinal()];
    }

    // A light can attach before its mounting block exists. Keep the recessed outline for picking.
    @Override
    public VoxelShape getSidesShape(BlockState state, BlockView world, BlockPos pos) {
        return state.get(LAYERS) == 8 ? VoxelShapes.fullCube() : SUPPORT;
    }

    @Override
    public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        return SHAPES[state.get(LAYERS)-1][Mount.NONE.ordinal()];
    }

    @Override
    public int getOpacity(BlockState state, BlockView world, BlockPos pos) {
        return state.get(LAYERS) == 8 ? world.getMaxLightLevel() : 0;
    }
}
