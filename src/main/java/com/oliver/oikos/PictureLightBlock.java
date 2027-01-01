package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.piston.PistonBehavior;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.ActionResult;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Hand;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import net.minecraft.world.WorldView;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;

/** Fixed fittings. Wall fixtures stay in the cell outside the wall as their mounts follow the panel. */
public class PictureLightBlock extends FurnitureBlock {
    public static final BooleanProperty LIT = Properties.LIT;
    public enum Size implements StringIdentifiable {
        SMALL, LARGE, GRAND;
        @Override public String asString() { return name().toLowerCase(java.util.Locale.ROOT); }
    }

    public static final EnumProperty<Size> SIZE = EnumProperty.of("size", Size.class, Size.SMALL, Size.LARGE);
    public static final EnumProperty<Size> CANDLE_SIZE = EnumProperty.of("size", Size.class);

    public static EnumProperty<Size> sizeProperty(LightFixture fixture) {
        return fixture == LightFixture.GOTHIC_DESK ? CANDLE_SIZE : SIZE;
    }

    public enum Shade implements StringIdentifiable {
        SQUARE, ROUND;
        @Override public String asString() { return this == ROUND ? "round" : "square"; }
    }

    public static final EnumProperty<Shade> SHADE = EnumProperty.of("shade", Shade.class);

    // Preserve the Gothic shade property in existing builds. Modern lamps already use shade for shape.
    public static final EnumProperty<SilkColour> SILK = SilkColour.legacyProperty("shade");
    public static final EnumProperty<SilkColour> FABRIC = EnumProperty.of("silk", SilkColour.class);

    public static EnumProperty<SilkColour> silkProperty(LightFixture fixture) {
        return fixture == LightFixture.GOTHIC_TABLE ? SILK : FABRIC;
    }

    public static Direction facing(BlockState state) {
        return state.contains(FACING) ? state.get(FACING) : Direction.NORTH;
    }

    public static boolean large(BlockState state) {
        return state.contains(SIZE) ? state.get(SIZE) == Size.LARGE
                : state.contains(CANDLE_SIZE) && state.get(CANDLE_SIZE) == Size.LARGE;
    }

    public static boolean grand(BlockState state) {
        return state.contains(CANDLE_SIZE) && state.get(CANDLE_SIZE) == Size.GRAND;
    }

    public static final IntProperty OFFSET = IntProperty.of("offset", 0, 7);
    public static final BooleanProperty EXTENDED = BooleanProperty.of("extended");
    // Preserve existing saved facings. A diagonal turns an additional
    // 45° clockwise around the base.
    public static final BooleanProperty DIAGONAL = BooleanProperty.of("diagonal");
    private static final double COS_45 = Math.sqrt(.5);

    public static boolean diagonal(BlockState state) {
        return state.contains(DIAGONAL) && state.get(DIAGONAL);
    }

    static BlockState deskFacing(BlockState state, int eighths) {
        return state.with(FACING, Direction.fromHorizontal((eighths & 7) / 2)).with(DIAGONAL, (eighths & 1) != 0);
    }

    static BlockState deskPlacement(BlockState state, float playerYaw) {
        // As before, the shade points back at the person placing it.
        return deskFacing(state, Math.round(playerYaw / 45) + 4);
    }

    /** The sculpture arm brings either aperture to 55/64 from the plate.
     * Only the arm extends, never the rose or shade. */
    public static double extension(BlockState state) {
        if (state == null || !state.contains(EXTENDED) || !state.get(EXTENDED)) return 0;
        return (55 - ((PictureLightBlock) state.getBlock()).fixture.sourceDepth) / 64;
    }

    static PictureLightBlock create(Settings settings, LightFixture fixture) {
        if (fixture.spotlight()) return new Spotlight(settings, fixture);
        if (fixture.pendant()) return new CeilingLightBlock(settings, fixture);
        if (fixture.picture()) return new Picture(settings, fixture);
        if (fixture == LightFixture.GOTHIC_DESK) return new Candlestick(settings);
        if (fixture.deskLamp()) return new DeskLamp(settings, fixture);
        if (fixture == LightFixture.MODERN_TABLE) return new ModernTableLamp(settings);
        if (fixture == LightFixture.GOTHIC_TABLE) return new GothicTableLamp(settings);
        if (fixture == LightFixture.GEORGIAN_TABLE) return new FabricTableLamp(settings, fixture);
        if (fixture.mount == LightFixture.Mount.WALL) return new WallLight(settings, fixture);
        return new PictureLightBlock(settings, fixture);
    }

    /** A round, fixed-size downlight has just the two power states. */
    private static final class Spotlight extends PictureLightBlock {
        private static final java.util.Map<Double, VoxelShape> DISCS = new java.util.concurrent.ConcurrentHashMap<>();

        Spotlight(Settings settings, LightFixture fixture) { super(settings, fixture); }

        @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(LIT);
        }

        @Override public BlockState rotate(BlockState state, BlockRotation rotation) { return state; }
        @Override public BlockState mirror(BlockState state, BlockMirror mirror) { return state; }
        @Override public boolean projects(BlockState state, int dx, int dz) { return false; }

        @Override public @Nullable BlockState getPlacementState(ItemPlacementContext context) {
            return context.getSide() == Direction.DOWN ? getDefaultState() : null;
        }

        @Override public boolean canPlaceAt(BlockState state, WorldView world, BlockPos pos) {
            var above = pos.up();
            return SpotlightMount.rise(world, above, world.getBlockState(above)) >= 0;
        }

        @Override public BlockState getStateForNeighborUpdate(BlockState state, Direction side, BlockState neighbour,
                                                              WorldAccess world, BlockPos pos, BlockPos neighbourPos) {
            return side == Direction.UP && SpotlightMount.rise(world, neighbourPos, neighbour) < 0
                    ? Blocks.AIR.getDefaultState() : state;
        }

        @Override public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return DISCS.computeIfAbsent(SpotlightMount.rise(world, pos), rise -> {
                double y = 1 + rise;
                return VoxelShapes.union(VoxelShapes.cuboid(.44, y-.01, .475, .56, y, .525),
                        VoxelShapes.cuboid(.45, y-.01, .45, .55, y, .55),
                        VoxelShapes.cuboid(.475, y-.01, .44, .525, y, .56));
            });
        }
    }

    private static final class Candlestick extends PictureLightBlock {
        Candlestick(Settings settings) { super(settings, LightFixture.GOTHIC_DESK); }
        @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(FACING, LIT, CANDLE_SIZE, DIAGONAL);
        }
    }

    private static final class DeskLamp extends PictureLightBlock {
        DeskLamp(Settings settings, LightFixture fixture) { super(settings, fixture); }
        @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            super.appendProperties(builder);
            builder.add(DIAGONAL);
        }
    }

    private static final class GothicTableLamp extends PictureLightBlock {
        GothicTableLamp(Settings settings) { super(settings, LightFixture.GOTHIC_TABLE); }
        @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            super.appendProperties(builder);
            builder.add(SILK);
        }
    }

    private static class FabricTableLamp extends PictureLightBlock {
        FabricTableLamp(Settings settings, LightFixture fixture) { super(settings, fixture); }
        @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            super.appendProperties(builder);
            builder.add(FABRIC);
        }
    }

    private static final class ModernTableLamp extends FabricTableLamp {
        ModernTableLamp(Settings settings) { super(settings, LightFixture.MODERN_TABLE); }
        @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            super.appendProperties(builder);
            builder.add(SHADE);
        }
    }

    private static class WallLight extends PictureLightBlock {
        WallLight(Settings settings, LightFixture fixture) { super(settings, fixture); }
        @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            super.appendProperties(builder);
            builder.add(OFFSET);
        }
    }

    private static final class Picture extends WallLight {
        Picture(Settings settings, LightFixture fixture) { super(settings, fixture); }
        @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            super.appendProperties(builder);
            builder.add(EXTENDED);
        }
    }

    private final LightFixture fixture;
    private final VoxelShape[][] outlines, alternateOutlines, largeOutlines, largeAlternateOutlines, grandOutlines;

    public PictureLightBlock(Settings settings, LightFixture fixture) {
        super(settings.noCollision().nonOpaque().dynamicBounds().luminance(state -> 0)
                .pistonBehavior(PistonBehavior.DESTROY));
        this.fixture = fixture;
        if (fixture.spotlight()) {
            // All finishes share the same disc, independent of orientation and power.
            outlines = alternateOutlines = largeOutlines = largeAlternateOutlines = grandOutlines = new VoxelShape[0][];
            setDefaultState(getDefaultState().with(LIT, true));
            return;
        }
        boolean alternate = fixture.picture() || fixture == LightFixture.MODERN_TABLE;
        outlines = shapes(Size.SMALL, false);
        largeOutlines = shapes(Size.LARGE, false);
        grandOutlines = fixture == LightFixture.GOTHIC_DESK ? shapes(Size.GRAND, false) : largeOutlines;
        alternateOutlines = alternate ? shapes(Size.SMALL, true) : outlines;
        largeAlternateOutlines = alternate ? shapes(Size.LARGE, true) : largeOutlines;
        var state = getDefaultState().with(FACING, Direction.NORTH).with(LIT, true);
        if (state.contains(DIAGONAL)) state = state.with(DIAGONAL, false);
        if (state.contains(OFFSET)) state = state.with(OFFSET, 0);
        if (state.contains(EXTENDED)) state = state.with(EXTENDED, false);
        if (state.contains(SHADE)) state = state.with(SHADE, Shade.SQUARE);
        if (fixture.tableLamp()) state = state.with(silkProperty(fixture), SilkColour.IVORY);
        setDefaultState(state.with(sizeProperty(fixture), Size.SMALL));
    }

    private static final int PARTS = CeilingLightBlock.Part.values().length;

    public static int cofferLayers(BlockView world, BlockPos pos) {
        if (world == null || pos == null) return 0;
        var support = JoineryBlock.read(world, pos.up());
        return support != null && support.getBlock() instanceof CofferedCeilingBlock ? support.get(Properties.LAYERS) : 0;
    }

    /** The broad bezel spans the perimeter. Small fittings sit inside it. */
    public static double flushRise(int layers, boolean large) {
        return layers == 0 ? 0 : large ? CofferedCeilingBlock.rim(layers) : CofferedCeilingBlock.deck(layers);
    }

    private VoxelShape[][] shapes(Size size, boolean alternate) {
        boolean large = size == Size.LARGE;
        int variants = deskMounted() || wallMounted() ? 8 : fixture.pendant() ? PARTS * 9 : 9;
        var shapes = new VoxelShape[fixture.deskLamp() ? 8 : 4][variants];
        for (int heading = 0; heading < shapes.length; heading++) {
            var front = Direction.fromHorizontal(heading & 3);
            var row = shapes[heading];
            if (fixture.pendant()) {
                for (var role : CeilingLightBlock.Part.values()) {
                    row[role.ordinal()] = new Outline(front, fixture, role, large, alternate, 0).shape;
                    for (int n = 1; n <= 8; n++) {
                        row[PARTS * n + role.ordinal()] = switch (role) {
                            case SINGLE, TOP -> n == 2 ? row[PARTS + role.ordinal()] :
                                    new Outline(front, fixture, role, large, alternate, 64 * CofferedCeilingBlock.deck(n)).shape;
                            default -> row[role.ordinal()];
                        };
                    }
                }
                continue;
            }
            var shape = new Outline(front, fixture, CeilingLightBlock.Part.SINGLE, size, alternate, 0, heading >= 4).shape;
            row[0] = shape;
            if (fixture.mount == LightFixture.Mount.CEILING) {
                for (int n = 1; n <= 8; n++) row[n] = shape.offset(0, flushRise(n, large), 0);
                continue;
            }
            for (int i = 1; i < variants; i++) {
                row[i] = deskMounted() ? shape.offset(0, -i / 8.0, 0)
                        : shape.offset(-i * front.getOffsetX() / 8.0, 0, -i * front.getOffsetZ() / 8.0);
            }
        }
        return shapes;
    }

    public LightFixture fixture() {
        return fixture;
    }

    public boolean deskMounted() {
        return fixture.mount == LightFixture.Mount.DESK;
    }

    public boolean wallMounted() {
        return fixture.mount == LightFixture.Mount.WALL;
    }

    /** Picking geometry in the same local 64ths as the turned meshes. Keep the
     * empty space between suspension rods and through the iron hoop selectable. */
    private static final class Outline {
        private final Direction front;
        private final boolean diagonal;
        private final double base, depth, extra;
        private final ArrayDeque<VoxelShape> pieces = new ArrayDeque<>();
        private final VoxelShape shape;

        Outline(Direction front, LightFixture fixture, CeilingLightBlock.Part role, boolean large, boolean alternate, double rise) {
            this(front, fixture, role, large ? Size.LARGE : Size.SMALL, alternate, rise, false);
        }

        Outline(Direction front, LightFixture fixture, CeilingLightBlock.Part role, Size size, boolean alternate,
                double rise, boolean diagonal) {
            boolean large = size == Size.LARGE;
            this.front = front;
            this.diagonal = diagonal;
            base = fixture.mountY;
            extra = alternate && fixture.picture() ? 55 - fixture.sourceDepth : 0;
            depth = fixture.mount == LightFixture.Mount.WALL ? 0 : 32;
            boolean canopy = role == CeilingLightBlock.Part.SINGLE || role == CeilingLightBlock.Part.TOP;
            boolean body = role == CeilingLightBlock.Part.SINGLE || role == CeilingLightBlock.Part.BOTTOM;
            switch (fixture) {
                case GEORGIAN_PICTURE -> {
                    part(6.25, -3.5, 3.5, 0, 2);
                    part(3.5, -6.25, 6.25, 0, 2);
                    part(5.25, -5.25, 5.25, 0, 2);
                    part(3, -3, 3, 2, 4);
                    part(2.375, -1.25, 1.25, 4, 7);
                    part(1, -.5, 3, 5.6, 10.5);
                    part(1, 1.5, 4, 10.5, 21.5);
                    part(1, -.5, 3, 21.5, 26);
                    part(1, -3.5, 1, 26, 30.5);
                    part(2.375, -5.5, -1.25, 28.5, 32.5);
                    part(large ? 36 : 18, -10, -5.5, 26.5, 34.5);
                }
                case MODERN_PICTURE -> {
                    part(6.75, -2.75, 2.75, 0, 1.5);
                    part(1.25, -1.25, 1.25, 1.5, 19);
                    part(1, -3.5, .5, 18, 22);
                    part(1, -5.5, -2, 20, 23.5);
                    part(large ? 40 : 20, -10.375, -5, 19.75, 25.25);
                }
                case GEORGIAN_TABLE -> {
                    if (large) {
                        disc(7.4, 0, 1.55);
                        disc(4, 1.55, 4.5);
                        box(6.75, 2.55, 2.25, 1.35, 2.25, 1.28);
                        disc(1.5, 4.5, 39.6);
                        disc(17.8, 39.6, 51);
                        disc(17, 51, 62);
                        break;
                    }
                    disc(4.9, 0, 1.55);
                    disc(2.65, 1.55, 4.5);
                    box(4.5, 1.7, 1.5, 1.35, 2.25, .85);
                    disc(1, 4.5, 39.6);
                    disc(8.9, 39.6, 46);
                    disc(8.5, 46, 52.5);
                }
                case MODERN_TABLE -> {
                    if (large) {
                        part(12, 0, 24.4, -12, 12);
                        part(2, 24.4, 24.8, -2, 2);
                        part(1, 24.8, 31.7, -1, 1);
                        if (alternate) {
                            disc(30.72, 31.7, 46);
                            disc(28.5, 46, 60);
                        } else {
                            part(27.14, 31.7, 46, -27.14, 27.14);
                            part(25.2, 46, 60, -25.2, 25.2);
                        }
                        break;
                    }
                    part(8, 0, 16.4, -8, 8);
                    part(1.55, 16.4, 16.75, -1.55, 1.55);
                    part(.85, 16.75, 23.7, -.85, .85);
                    if (alternate) {
                        disc(15.36, 23.7, 33);
                        disc(14.25, 33, 42.5);
                    } else {
                        part(13.57, 23.7, 33, -13.57, 13.57);
                        part(12.6, 33, 42.5, -12.6, 12.6);
                    }
                }
                case GOTHIC_TABLE -> {
                    if (large) {
                        disc(11.25, 0, 5.6);
                        disc(6.8, 5.6, 30.8);
                        disc(28, 30.8, 40.6);
                        disc(24, 40.6, 47.6);
                        disc(20, 47.6, 54.6);
                        disc(3, 54.6, 60.2);
                        break;
                    }
                    disc(7.5, 0, 4);
                    disc(4.5, 4, 22);
                    disc(14, 22, 29);
                    disc(12, 29, 34);
                    disc(10, 34, 39);
                    disc(2, 39, 43);
                }
                case MODERN_WALL -> {
                    part(2.75, -6.75, 6.75, 0, 1.5);
                    part(1.5, -3, 1, 1.5, 11.5);
                    if (large) part(7, -3, -.5, 9.5, 11.5);
                    for (int x : large ? new int[]{-6, 6} : new int[]{0}) {
                        box(x, 10.25, 3.75, -6, -3, 3.75);
                        box(x, 9.75, 5.25, -18.75, -5.5, 5.75);
                    }
                }
                case GEORGIAN_WALL -> {
                    if (large) {
                        part(5, -24, -14, 0, 5);
                        part(17, -16, 0, 0, 17);
                        part(27.5, -10, 11, 0, 27.5);
                        part(31.5, -2, 11, 0, 16);
                        part(16, -2, 11, 27.5, 32.5);
                        break;
                    }
                    part(2.5, -12, -7, 0, 2.5);
                    part(8.5, -8, 0, 0, 8.5);
                    part(13.75, -5, 5.5, 0, 13.75);
                    part(15.75, -1, 5.5, 0, 8);
                    part(8, -1, 5.5, 13.75, 16.25);
                }
                case GOTHIC_WALL -> {
                    part(1.75, -13, 13, 0, 2);
                    part(4.25, -8.75, 8.75, 0, 1.75);
                    part(3.5, -9, 0, 1, 6);
                    double span = large ? 26 : 11;
                    double reach = large ? 18 : 14.75;
                    for (int x : new int[]{-1, 1}) {
                        box(span*.54*x, reach*.6, span*.35, -10.75, -3.25, reach*.33);
                        box(span*x, reach, 4, -10, .75, 4);
                        box(span*x, reach, 1.75, 0, 17.5, 1.75);
                    }
                    if (large) {
                        part(1.5, -9.5, 1, 2, 24);
                        part(4, -.5, 4, 20, 28);
                        part(1.75, 4, 21.6, 22.25, 25.75);
                    }
                }
                case MODERN_DESK -> {
                    if (large) {
                        part(12.4, 0, 2.25, -17.2, 7.65);
                        part(1.6, 2, 42, -11, -7.5);
                        part(1.25, 41, 46, -9, -4);
                        part(1.25, 45, 48.25, -6, 7);
                        part(1.25, 41, 46, 5, 10);
                        part(1.5, 38, 42, 8, 11.5);
                        part(15.5, 34, 39.25, -1, 22);
                        part(22.5, 29, 36, -5, 28);
                        break;
                    }
                    part(8.25, 0, 2.25, -13, 3.5);
                    part(1.5, 2, 28, -11, -7.5);
                    part(1.25, 27, 32, -9, -4);
                    part(1.25, 31, 34.25, -6, 7);
                    part(1.25, 27, 32, 5, 10);
                    part(1.5, 24, 28, 8, 11.5);
                    part(7.75, 20, 25.25, 2, 19);
                    part(11.25, 15.75, 22, .75, 22.75);
                }
                case GEORGIAN_DESK -> {
                    if (large) {
                        part(12.4, 0, 5.6, -14.7, 10.5);
                        part(3.4, 5.6, 28, -5.65, 1.5);
                        part(25, 22.4, 28, -5.25, 5.25);
                        for (int x : new int[]{-1, 1}) box(29*x, 3, 4.5, 25, 42, 7.125);
                        part(35, 37.8, 44.8, -1.5, 9.75);
                        part(27, 36.4, 49, -3, 14.25);
                        box(21, 9.6, 1.5, 22.4, 40.6, 1.5);
                        break;
                    }
                    part(8.25, 0, 4, -9.75, 7);
                    part(2.25, 4, 20, -3.75, 1);
                    part(12, 16, 20, -3.5, 3.5);
                    for (int x : new int[]{-1, 1}) box(13.5*x, 2, 2.5, 18, 30, 4.75);
                    part(17.5, 27, 32, -1, 6.5);
                    part(12.5, 26, 35, -2, 9.5);
                    box(9.6, 6.4, 1, 16, 29, 1);
                }
                case GOTHIC_DESK -> {
                    if (size == Size.GRAND) {
                        // Leave the open spaces between the three pairs of scrolls pickable through.
                        part(3.5, 0, 5, -14.6, -7);
                        for (int sign : new int[]{-1, 1}) box(sign * 10.5, 6, 3, 0, 6, 2.5);
                        disc(9, 4, 10);
                        part(3, 8, 57, -3, 3);
                        disc(5, 54, 60);
                        part(1.9, 60, 84, -1.9, 1.9);
                        for (int sign : new int[]{-1, 1}) {
                            box(sign * 5.5, 0, 4.5, 35, 44.5, 1.5);
                            box(sign * 10.5, 0, 2.8, 39, 48, 1.5);
                            box(sign * 8, 0, 7, 25.5, 33, 1.5);
                            box(sign * 17.5, 0, 4, 29, 37, 1.5);
                            box(sign * 23.5, 0, 4, 34.5, 40, 1.5);
                            box(sign * 12.5, 0, 11.5, 14.5, 24, 1.5);
                            box(sign * 26, 0, 4.5, 18, 26, 1.5);
                            box(sign * 34.5, 0, 6, 24, 31.5, 1.5);
                            for (int tier = 0; tier < 3; tier++) {
                                double x = 13 + 13.5 * tier, y = 53 - 8 * tier;
                                box(sign*x, 0, 1.8, y-12, y-4, 1.8);
                                box(sign*x, 0, 4.3, y-4, y+1, 4.3);
                                box(sign*x, 0, 1.6, y, y+22, 1.6);
                            }
                        }
                        break;
                    }
                    part(7, 0, 6, -8, 5.25);
                    part(2, 5, 20, -2, 2);
                    disc(5.5, 18, 21);
                    part(1.75, 21, large ? 47 : 40.75, -1.75, 1.75);
                    if (large) for (int sign : new int[]{-1, 1}) {
                        box(sign*7, 0, 7, 9, 15, 1.5);
                        box(sign*14, 0, 3.8, 12, 21, 3.8);
                        box(sign*14, 0, 1.75, 21, 38, 1.75);
                    }
                }
                case MODERN_FLUSH -> {
                    if (large) {
                        disc(28.3, -2, 0);
                        disc(34.9, -6.5, -1.5);
                        disc(31, -8, -6);
                        break;
                    }
                    disc(12.5, -2, 0);
                    disc(17.5, -6.5, -1.5);
                    disc(13.5, -8, -6);
                }
                case GEORGIAN_FLUSH -> {
                    if (large) {
                        disc(33.5, -6, 0);
                        disc(30, -9, -6);
                        disc(24, -12, -9);
                        disc(10, -13.5, -12);
                        disc(2.5, -16.75, -13.5);
                        break;
                    }
                    disc(16.75, -6, 0);
                    disc(15, -9, -6);
                    disc(12, -12, -9);
                    disc(5, -13.5, -12);
                    disc(2.5, -16.75, -13.5);
                }
                case MODERN_PENDANT -> {
                    if (canopy) part(rise == 0 ? 35.75 : 18.75, rise - 2.75, rise, -2.75, 2.75);
                    if (rise == 0) {
                        for (int x : new int[]{-32, 32}) box(x, 0, 1, body ? -44 : -64, canopy ? -2.75 : 0, 1);
                    } else {
                        stays(2, 0, 15, 32, rise - 2.75, body ? -41.5 : -64);
                        if (body) for (int x : new int[]{-32, 32}) box(x, 0, 1, -44, -41.5, 1);
                    }
                    if (body && large) {
                        for (int x : new int[]{-32, 32}) box(x, 0, 1, -44, -42, 12);
                        for (int z : new int[]{-12, 12}) box(0, z, 56, -51, -43, 4);
                    } else if (body) part(56, -51, -43, -4, 4);
                }
                case GEORGIAN_PENDANT -> {
                    if (canopy) {
                        disc(7.75, rise - 3, rise);
                        disc(2.5, rise - 8, rise - 3);
                    } else if (body) {
                        disc(5.5, -3, 0);
                        disc(1.5, -6.5, -3);
                    }
                    if (!body) {
                        part(1.75, -64, canopy ? rise - 8 : 0, -1.75, 1.75);
                        break;
                    }
                    if (large) {
                        stays(3, .34, 4.5, 56.5, rise - 1, -39);
                        disc(57.5, -45, -38);
                        disc(51, -49, -45);
                        disc(42, -52, -49);
                        disc(30, -55, -52);
                        disc(15, -57, -55);
                        disc(3.25, -60.5, -57);
                        break;
                    }
                    stays(3, .34, 4.5, 28, rise - 1, -39);
                    disc(28.75, -45, -38);
                    disc(25.5, -49, -45);
                    disc(21, -52, -49);
                    disc(15, -55, -52);
                    disc(7.5, -57, -55);
                    disc(3.25, -60.5, -57);
                }
                case GOTHIC_PENDANT -> {
                    if (canopy) disc(6.25, rise - 4, rise);
                    if (body || canopy) disc(2.5, rise - 10.25, canopy ? rise - 4 : 0);
                    if (!body) {
                        part(1.75, -64, canopy ? rise - 10.25 : 0, -1.75, 1.75);
                        break;
                    }
                    double radius = large ? 63.84 : 31.92;
                    int count = large ? 16 : 8;
                    stays(3, Math.PI / 2 - .151, 2, radius, rise - 7, -53);
                    for (int i = 0; i < 3; i++) {
                        double angle = i * 2 * Math.PI / 3 + .151;
                        box(radius * Math.sin(angle), radius * Math.cos(angle), 1.25, -61.6, -52, 1.25);
                    }
                    for (int i = 0; i < count; i++) {
                        double angle = (i + .5) * 2 * Math.PI / count + .151;
                        double x = radius * Math.sin(angle), z = radius * Math.cos(angle);
                        box(x, z, 3, -54, -49, 3);
                        box(x, z, 1.5, -49, -32, 1.5);
                    }
                    // Sixteen short sections approximate the open wheel.
                    for (int i = 0; i < 16; i++) {
                        double angle = i * Math.PI / 8;
                        double x = Math.cos(angle), z = Math.sin(angle);
                        double arc = radius * .203;
                        box(radius*x, radius*z, 1.5 + arc*Math.abs(z), -57.5, -52.75, 1.5 + arc*Math.abs(x));
                    }
                }
            }
            // Pairwise unions avoid rebuilding the entire stepped suspension for each small link.
            while (pieces.size() > 1) {
                pieces.add(VoxelShapes.combine(pieces.remove(), pieces.remove(), BooleanBiFunction.OR));
            }
            shape = SelectionOutline.lamp(pieces.remove(), rise > 0);
        }

        private void stays(int count, double phase, double topRadius, double radius, double top, double bottom) {
            for (int i = 0; i < count; i++) {
                double a = phase + i * 2 * Math.PI / count;
                double x = Math.cos(a), z = Math.sin(a);
                for (int j = 0; j < 6; j++) {
                    double r = topRadius + (radius - topRadius) * (j + .5) / 6;
                    double padding = (radius - topRadius) / 12;
                    box(r*x, r*z, 1.5 + padding*Math.abs(x),
                            top + (bottom-top)*(j+1)/6, top + (bottom-top)*j/6, 1.5 + padding*Math.abs(z));
                }
            }
        }

        private void disc(double r, double low, double high) {
            part(r, low, high, -.5*r, .5*r);
            part(.5*r, low, high, -r, r);
            part(.82*r, low, high, -.82*r, .82*r);
        }

        private void part(double halfWidth, double low, double high, double near, double far) {
            if (near > 12) near += extra;
            if (far > 12) far += extra;
            box(0, (near + far) / 2, halfWidth, low, high, (far - near) / 2);
        }

        private void box(double x, double z, double halfWidth, double low, double high, double halfDepth) {
            double dx = front.getOffsetX(), dz = front.getOffsetZ();
            double cx = 32 + (depth + z - 32)*dx + x*dz;
            double cz = 32 + (depth + z - 32)*dz - x*dx;
            double hx = dx == 0 ? halfWidth : halfDepth, hz = dz == 0 ? halfWidth : halfDepth;
            if (diagonal) {
                // Slice the rotated rectangle every two model units. One
                // bounding box would fill the empty space around a long arm.
                double x0 = 32 + (cx - cz) * COS_45, z0 = 32 + (cx + cz - 64) * COS_45;
                double extent = (hx + hz) * COS_45;
                int count = (int) Math.ceil(extent);
                for (int i = 0; i < count; i++) {
                    double a = extent * (2.0 * i / count - 1);
                    double b = extent * (2.0 * (i + 1) / count - 1);
                    // |x + z| <= sqrt(2) * hx and |z - x| <= sqrt(2) * hz.
                    double near = Math.max(-extent, Math.max(-hx / COS_45 - b, a - hz / COS_45));
                    double far = Math.min(extent, Math.min(hx / COS_45 - a, b + hz / COS_45));
                    pieces.add(VoxelShapes.cuboid((x0+a)/64, (base+low)/64, (z0+near)/64,
                            (x0+b)/64, (base+high)/64, (z0+far)/64));
                }
                return;
            }
            var part = VoxelShapes.cuboid((cx-hx)/64, (base+low)/64, (cz-hz)/64,
                    (cx+hx)/64, (base+high)/64, (cz+hz)/64);
            pieces.add(part);
        }
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, LIT, SIZE);
    }

    @Override
    public BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, BlockMirror mirror) {
        var front = mirror.apply(state.get(FACING));
        if (mirror != BlockMirror.NONE && diagonal(state)) front = front.rotateYCounterclockwise();
        return state.with(FACING, front);
    }

    @Override
    @Nullable
    public BlockState getPlacementState(ItemPlacementContext context) {
        var side = context.getSide();
        if (fixture.deskLamp() && context.getPlayer() != null) {
            return side == Direction.UP ? deskPlacement(getDefaultState(), context.getPlayerYaw()) : null;
        }
        var front = wallMounted() && side.getAxis().isHorizontal() ? side : context.getHorizontalPlayerFacing().getOpposite();
        return wallMounted() || side == supportFace(front)
                ? getDefaultState().with(FACING, front) : null;
    }

    private Direction supportFace(Direction front) {
        return switch (fixture.mount) {
            case WALL -> front;
            case DESK -> Direction.UP;
            case CEILING -> Direction.DOWN;
        };
    }

    static boolean supports(BlockState support, BlockView world, BlockPos pos, Direction face) {
        if (face == Direction.UP && (support.getBlock() instanceof TableBlock
                || support.getBlock() instanceof DressingTableBlock
                || recess64(support, world, pos) > 0)) return true;
        if (face.getAxis().isHorizontal() && support.getBlock() instanceof PanellingBlock) {
            return PanellingBlock.panelFace(support, face) != null;
        }
        return support.isSideSolidFullSquare(world, pos, face);
    }

    @Override
    public boolean canPlaceAt(BlockState state, WorldView world, BlockPos pos) {
        if (wallMounted()) return true;
        var face = supportFace(state.get(FACING));
        var support = pos.offset(face.getOpposite());
        return supports(world.getBlockState(support), world, support, face);
    }

    @Override
    public BlockState getStateForNeighborUpdate(BlockState state, Direction side, BlockState neighbour,
                                                WorldAccess world, BlockPos pos, BlockPos neighbourPos) {
        if (wallMounted()) return state;
        var front = supportFace(state.get(FACING));
        return side == front.getOpposite() && !supports(neighbour, world, neighbourPos, front)
                ? Blocks.AIR.getDefaultState() : state;
    }

    // A desk light owns the cell above its board. For other mods accept flat,
    // full-width layers or slabs without depending on a particular "top" flag.
    private static int recess64(BlockState support, BlockView world, BlockPos pos) {
        if (support == null) return 0;
        if (TableBlock.isLow(support)) return 32;
        if (support.getBlock() instanceof BedsideBlock) return 64 - BedsideBlock.HEIGHT;
        if (!support.contains(Properties.LAYERS) && !support.contains(Properties.SLAB_TYPE)) return 0;
        var shape = support.getOutlineShape(world, pos);
        if (shape.isEmpty()) return 0;
        double height = shape.getMax(Direction.Axis.Y);
        if (height <= 0 || height >= 1 || height * 8 != Math.rint(height * 8)) return 0;
        var board = VoxelShapes.cuboid(0, 0, 0, 1, height, 1);
        return VoxelShapes.matchesAnywhere(board, shape, BooleanBiFunction.NOT_SAME) ? 0 : 64 - (int) (height * 64);
    }

    public static int deskDrop64(BlockView world, BlockPos pos) {
        var below = pos.down();
        return recess64(world.getBlockState(below), world, below);
    }

    public static double inset(BlockView world, BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof SwitchBlock plate) return plate.inset(world, pos, state);
        return state.getBlock() instanceof PictureLightBlock light && light.wallMounted()
                ? Math.min(7, PanellingBlock.insetEighths(world, pos, state.get(FACING)) + state.get(OFFSET)) / 8.0 : 0;
    }

    public static double sourceDepth(BlockState state) {
        var fixture = ((PictureLightBlock) state.getBlock()).fixture();
        double depth = !large(state) ? fixture.sourceDepth : switch (fixture) {
            case GOTHIC_WALL -> 20;
            case GEORGIAN_WALL -> 2 * fixture.sourceDepth;
            case GEORGIAN_DESK -> 32 + 1.5 * (fixture.sourceDepth - 32);
            default -> fixture.sourceDepth;
        };
        return depth / 64 + extension(state);
    }

    /** Absolute centre of the light aperture or candle flame. */
    public static Vec3d source(BlockView world, BlockPos pos, BlockState state) {
        var fixture = ((PictureLightBlock) state.getBlock()).fixture();
        double drop = fixture.mount == LightFixture.Mount.DESK ? deskDrop64(world, pos) / 64.0 : 0;
        // Mean height of the central flame and three descending pairs, in model units.
        double height = grand(state) ? 67 : fixture.sourceY;
        if (fixture.spotlight()) return Vec3d.ofBottomCenter(pos).add(0, height / 64 + SpotlightMount.rise(world, pos), 0);
        if (fixture.mount == LightFixture.Mount.CEILING && !fixture.pendant()) {
            height += 64 * flushRise(cofferLayers(world, pos), large(state));
        }
        if (large(state)) height = switch (fixture) {
            case GOTHIC_WALL -> 58;
            case GOTHIC_DESK -> 38.5;
            case GEORGIAN_DESK, GOTHIC_TABLE -> height * 1.4;
            case GEORGIAN_WALL -> fixture.mountY + 2 * (height - fixture.mountY);
            case MODERN_TABLE -> height + 8;
            case MODERN_DESK -> height + 14;
            default -> height;
        };
        var centre = Vec3d.ofBottomCenter(pos).add(0, height / 64 - drop, 0);
        var front = state.get(FACING);
        double distance = sourceDepth(state) - .5 - inset(world, pos, state);
        if (!diagonal(state)) return centre.offset(front, distance);
        return centre.offset(front, distance * COS_45).offset(front.rotateYClockwise(), distance * COS_45);
    }

    @Override
    public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        // Starlight calls getCullingFace directly while checking chunk edges.
        // A wall mount, desk support or ceiling recess may be in that same
        // pending chunk. Only picking and rendering should resolve the mount.
        return VoxelShapes.empty();
    }

    @Override
    public boolean isTransparent(BlockState state, BlockView world, BlockPos pos) {
        return state.getFluidState().isEmpty();
    }

    @Override
    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        var front = state.get(FACING);
        int index = wallMounted() ? (int) (8 * inset(world, pos, state))
                : fixture.pendant() ? state.get(CeilingLightBlock.PART).ordinal() : 0;
        if (deskMounted()) index = deskDrop64(world, pos) / 8;
        if (fixture.mount == LightFixture.Mount.CEILING) {
            index += cofferLayers(world, pos) * (fixture.pendant() ? PARTS : 1);
        }
        boolean alternate = extension(state) > 0 || state.contains(SHADE) && state.get(SHADE) == Shade.ROUND;
        var shapes = grand(state) ? grandOutlines : large(state) ? (alternate ? largeAlternateOutlines : largeOutlines)
                : (alternate ? alternateOutlines : outlines);
        return shapes[front.getHorizontal() + (diagonal(state) ? 4 : 0)][index];
    }

    /** Owner minus ray cell for horizontal projections. */
    public boolean projects(BlockState state, int dx, int dz) {
        var front = state.get(FACING);
        // Wide roses and bowls can cross a diagonal. Recessed shades
        // also project backwards into the supporting panel's cell.
        if (wallMounted() && dx * front.getOffsetX() + dz * front.getOffsetZ() == 1) {
            return dx == front.getOffsetX() && dz == front.getOffsetZ() || large(state) && fixture.picture();
        }
        int role = fixture.pendant() ? state.get(CeilingLightBlock.PART).ordinal() : 0;
        var shapes = grand(state) ? grandOutlines : large(state) ? largeOutlines : outlines;
        var shape = shapes[front.getHorizontal() + (diagonal(state) ? 4 : 0)][role];
        return crosses(shape, Direction.Axis.X, dx) && crosses(shape, Direction.Axis.Z, dz);
    }

    private static boolean crosses(VoxelShape shape, Direction.Axis axis, int delta) {
        return delta == 0 || (delta > 0 ? shape.getMin(axis) < 0 : shape.getMax(axis) > 1);
    }

    @Override
    public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        Hand hand = Hand.MAIN_HAND;
        // The matching pendant can still lengthen its suspension from below.
        if (!PrimaryUse.available(state, player, hand)) return ActionResult.PASS;
        if (world.isClient) return ActionResult.SUCCESS;
        if (player.isSpectator() || !player.canModifyBlocks() || !world.canPlayerModifyAt(player, pos)) {
            return ActionResult.FAIL;
        }
        return world.setBlockState(pos, state.cycle(LIT), Block.NOTIFY_ALL)
                ? ActionResult.CONSUME : ActionResult.FAIL;
    }
}
