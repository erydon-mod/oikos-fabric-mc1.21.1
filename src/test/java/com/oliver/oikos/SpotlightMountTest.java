package com.oliver.oikos;

import com.oliver.oikos.client.DoorTargeting;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.enums.SlabType;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.state.property.Property;
import net.minecraft.util.Identifier;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static com.oliver.oikos.SpotlightMount.backing;
import static com.oliver.oikos.SpotlightMount.rise;
import static org.junit.jupiter.api.Assertions.*;

class SpotlightMountTest {
    private static final BlockPos OWNER = new BlockPos(15, 79, -16);

    private enum Mask implements StringIdentifiable {
        U00, U01, U08, U10, U80, UFF;
        @Override public String asString() { return name().toLowerCase(Locale.ROOT); }
    }
    private static final EnumProperty<Mask> MASK = EnumProperty.of("unused", Mask.class);

    @BeforeAll static void register() {
        BookshelfBlockTest.registerFurniture();
    }

    // Mirror the optional mod's registry and property contracts without loading its classes.
    private static BlockState erydon(String path, Property<?>... fields) {
        var block = new Block(AbstractBlock.Settings.create().nonOpaque()) {
            @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
                builder.add(fields);
            }
        };
        return Registry.register(Registries.BLOCK, Identifier.of("erydon", path), block).getDefaultState();
    }

    @Test void fitsAllOikosCeilingsAndEveryThicknessOfHorizontalTimber() {
        for (var coffer : Oikos.COFFERS) assertEquals(3d / 16, rise(coffer.getDefaultState()));
        for (var block : Registries.BLOCK) {
            if (!(block instanceof WoodLayerBlock layer) || layer.kind() != WoodLayerBlock.Kind.HORIZONTAL) continue;
            for (var state : block.getStateManager().getStates()) {
                double expected = state.get(WoodLayerBlock.TOP) ? 1 - state.get(Properties.LAYERS) / 8d : 0;
                assertEquals(expected, rise(state));
            }
        }
        assertEquals(0, rise(Blocks.STONE.getDefaultState()));
        var slab = Blocks.QUARTZ_SLAB.getDefaultState();
        for (var type : SlabType.values())
            assertEquals(type == SlabType.TOP ? .5 : 0, rise(slab.with(Properties.SLAB_TYPE, type)));
        assertEquals(-1, rise(Blocks.AIR.getDefaultState()));
        assertEquals(-1, rise(Blocks.OAK_FENCE.getDefaultState()));
        assertEquals(-1, rise(Oikos.POLISHED.get("oak_polished_layer_vertical").getDefaultState()));
    }

    @Test void undersideOfAThinCoverUsesItsVisibleFaceRegardlessOfFinish() {
        for (String finish : List.of("black", "white", "bronze", "silver")) {
            var cover = erydon("cover_spotlight_test_" + finish, Properties.FACING, Properties.WATERLOGGED);
            for (var side : Direction.values()) for (boolean wet : List.of(true, false)) {
                var state = cover.with(Properties.FACING, side).with(Properties.WATERLOGGED, wet);
                assertEquals(side == Direction.UP ? 15.94 / 16 : -1, rise(state), 1e-9);
                assertEquals(0, backing(rise(state)));
            }
        }
    }

    @Test void coverSharingACorniceOnlyFitsWithAFreeCentreAndAnUpperSkin() {
        var panel = BooleanProperty.of("panel");
        var obstructed = BooleanProperty.of("obstructed");
        var assembly = new Block(AbstractBlock.Settings.create().dynamicBounds().nonOpaque()) {
            @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
                builder.add(panel, obstructed);
            }
            @Override public net.minecraft.util.shape.VoxelShape getOutlineShape(BlockState state, BlockView world,
                    BlockPos pos, net.minecraft.block.ShapeContext context) {
                assertEquals(OWNER.up(), pos);
                var cornice = createCuboidShape(0, 12, 0, state.get(obstructed) ? 10 : 3, 16, 16);
                return state.get(panel) ? net.minecraft.util.shape.VoxelShapes.union(cornice,
                        createCuboidShape(0, 15.99, 0, 16, 16, 16)) : cornice;
            }
        };
        var upper = Registry.register(Registries.BLOCK, Identifier.of("erydon", "cornice_assembly"), assembly)
                .getDefaultState().with(panel, true).with(obstructed, false);
        assertEquals(15.94 / 16, rise(new Scene(upper), OWNER));
        for (var state : List.of(upper.with(panel, false), upper.with(obstructed, true)))
            assertEquals(-1, rise(new Scene(state), OWNER.up(), state));
    }

    @Test void cofferCentreStaysClearOfTheEdgeStemsAndCarvedRosette() {
        for (String prefix : List.of("", "test_marble_")) {
            var georgian = erydon(prefix + "ceiling_coffered_georgian_spotlight_test", MASK);
            var modern = erydon(prefix + "ceiling_coffered_modern_spotlight_test", MASK);
            var byzantine = erydon(prefix + "ceiling_coffered_byzantine_spotlight_test", MASK);
            for (var mask : Mask.values()) {
                assertEquals(15.5 / 16, rise(georgian.with(MASK, mask)));
                assertEquals((mask == Mask.U00 ? 15.5 : prefix.isEmpty() ? 14.5 : 14) / 16,
                        rise(modern.with(MASK, mask)));
                var state = byzantine.with(MASK, mask);
                double y = switch (mask) {
                    case U00 -> 14.57972;
                    case U01, U08 -> 13.51656;
                    default -> 13.5;
                };
                assertEquals(y / 16, rise(state));
                assertEquals((mask == Mask.U00 ? 15 : y) / 16, rise(state) + backing(rise(state)), 1e-9);
            }
        }
    }

    @Test void reverseStoneLayersAndVeneersDoNotUseTheInvisibleTargetingPost() {
        var thickness = IntProperty.of("layers", 1, 8);
        var upper = BooleanProperty.of("top");
        var stone = erydon("spotlight_test_layer", thickness, upper);
        var veneer = erydon("spotlight_test_layer_multiface", Properties.LAYERS, Properties.UP, Properties.DOWN,
                Properties.NORTH, Properties.SOUTH, Properties.EAST, Properties.WEST);
        for (var field : List.of(Properties.NORTH, Properties.SOUTH, Properties.EAST, Properties.WEST, Properties.DOWN))
            veneer = veneer.with(field, false);
        var timber = Oikos.PANELLING.get(0).getDefaultState();
        int ceiling = PanellingBlock.bit(Direction.UP);
        for (int count = 1; count <= 8; count++) {
            double lift = 1 - count / 8d;
            var slab = stone.with(thickness, count);
            assertEquals(lift, rise(slab.with(upper, true)));
            assertEquals(0, rise(slab.with(upper, false)));
            var top = veneer.with(Properties.LAYERS, count).with(Properties.UP, true);
            assertEquals(lift, rise(top));
            assertEquals(count < 8, SpotlightMount.helper(top));
            assertEquals(0, rise(top.with(Properties.DOWN, true)));
            assertFalse(SpotlightMount.helper(top.with(Properties.DOWN, true)));
            assertEquals(-1, rise(top.with(Properties.UP, false)));
            assertEquals(count < 4 ? lift : count == 4 ? -1 : 0, rise(top.with(Properties.NORTH, true)));
            var panel = timber.with(PanellingBlock.LAYERS, count);
            assertEquals(lift, rise(PanellingBlock.withFaces(panel, ceiling)));
            assertEquals(0, rise(PanellingBlock.withFaces(panel, ceiling | PanellingBlock.bit(Direction.DOWN))));
            assertEquals(rise(top.with(Properties.NORTH, true)),
                    rise(PanellingBlock.withFaces(panel, ceiling | PanellingBlock.bit(Direction.NORTH))));
        }
    }

    @Test void changesToTheSupportMoveTheOutlineAndApertureWithOneReadEach() {
        class Room implements BlockView {
            BlockState ceiling;
            int reads;
            public int getHeight() { return 384; }
            public int getBottomY() { return -64; }
            public BlockEntity getBlockEntity(BlockPos pos) { throw new AssertionError(); }
            public FluidState getFluidState(BlockPos pos) { throw new AssertionError(); }
            public BlockState getBlockState(BlockPos pos) {
                assertEquals(OWNER.up(), pos);
                reads++;
                return ceiling;
            }
        }
        var room = new Room();
        var top = Oikos.POLISHED.get("oak_polished_layer").getDefaultState().with(WoodLayerBlock.TOP, true);
        var lamps = Oikos.LIGHTS.stream().filter(light -> light.fixture().spotlight()).toList();
        assertEquals(4, lamps.size());
        for (var lamp : lamps) for (var state : lamp.getStateManager().getStates()) {
            for (int layers = 1; layers <= 8; layers++) {
                room.ceiling = top.with(Properties.LAYERS, layers);
                double lift = 1 - layers / 8d;
                room.reads = 0;
                assertSame(state, state.getStateForNeighborUpdate(Direction.UP, room.ceiling, null, OWNER, OWNER.up()));
                assertEquals(1 + lift, state.getOutlineShape(room, OWNER).getMax(Direction.Axis.Y), 1e-9);
                assertEquals(OWNER.getY() + lamp.fixture().sourceY / 64 + lift,
                        PictureLightBlock.source(room, OWNER, state).y, 1e-9);
                assertEquals(2, room.reads);
            }
            room.ceiling = Blocks.AIR.getDefaultState();
            assertTrue(state.getStateForNeighborUpdate(Direction.UP, room.ceiling, null, OWNER, OWNER.up()).isAir());
            assertEquals(0, rise(room, OWNER));
        }
    }

    @Test void lookingUpOrAcrossACoverKeepsTheTrueAimAndSendsTheOwnerCell() {
        var cover = erydon("cover_spotlight_target", Properties.FACING).with(Properties.FACING, Direction.UP);
        var world = new Scene(cover);
        var top = Vec3d.ofBottomCenter(OWNER.up());
        var ceilingHit = new BlockHitResult(top.add(0, 15.99 / 16, 0), Direction.DOWN, OWNER.up(), false);
        var hit = DoorTargeting.pick(world, top.add(0, -2, 0), ceilingHit, null, 4);
        assertEquals(top.y + 15.94 / 16 - .01, hit.getPos().y, 1e-7);
        checkPacket(world, hit);

        // A grazing ray never visits the owner's Y level.
        var point = top.add(0, 15.94 / 16 - .005, 0);
        for (var side : Direction.Type.HORIZONTAL) {
            var eye = point.offset(side, 2);
            var end = point.offset(side, -2);
            var miss = BlockHitResult.createMissed(end, side, BlockPos.ofFloored(end));
            var fromSide = DoorTargeting.pick(world, eye, miss, null, 4);
            assertEquals(side, fromSide.getSide());
            assertEquals(.06, fromSide.getPos().distanceTo(point), 1e-7);
            checkPacket(world, fromSide);
            var nearer = new BlockHitResult(point.offset(side, 1), side, OWNER.up().offset(side), false);
            assertSame(nearer, DoorTargeting.pick(world, eye, nearer, null, 4));
        }
    }

    @Test void aMultifaceSelectionPostDoesNotStealTheHitOrExtendReach() {
        var veneer = erydon("spotlight_target_layer_multiface", Properties.LAYERS, Properties.UP, Properties.DOWN,
                Properties.NORTH, Properties.SOUTH, Properties.EAST, Properties.WEST)
                .with(Properties.NORTH, false).with(Properties.SOUTH, false)
                .with(Properties.EAST, false).with(Properties.WEST, false)
                .with(Properties.LAYERS, 1).with(Properties.UP, true).with(Properties.DOWN, false);
        var world = new Scene(veneer);
        var post = Vec3d.ofBottomCenter(OWNER.up());
        var eye = post.add(0, -2, 0);
        var target = new BlockHitResult(post, Direction.DOWN, OWNER.up(), false);
        assertEquals(OWNER.up(), DoorTargeting.pick(world, eye, target, null, 2.5).getBlockPos());
        var hit = DoorTargeting.pick(world, eye, target, null, 3);
        assertEquals(post.y + .875 - .01, hit.getPos().y, 1e-7);
        checkPacket(world, hit);

        // At 45 degrees vanilla hits the side of the 4/16-wide picking post.
        // Oblique rays must still reach the disc, with the normal reach limit.
        var centre = post.add(0, .875 - .01, 0);
        for (var side : Direction.Type.HORIZONTAL) {
            var from = centre.offset(side, 2).add(0, -2, 0);
            var sideHit = new BlockHitResult(centre.offset(side, .125).add(0, -.125, 0),
                    side, OWNER.up(), false);
            assertEquals(OWNER.up(), DoorTargeting.pick(world, from, sideHit, null, 2.7).getBlockPos());
            var oblique = DoorTargeting.pick(world, from, sideHit, null, 3);
            assertEquals(0, centre.distanceTo(oblique.getPos()), 1e-7);
            checkPacket(world, oblique);
        }
    }

    private static void checkPacket(Scene world, BlockHitResult hit) {
        assertEquals(HitResult.Type.BLOCK, hit.getType());
        assertEquals(OWNER, hit.getBlockPos());
        assertEquals(OWNER.up(), BlockPos.ofFloored(hit.getPos()));
        var packet = DoorTargeting.interactionHit(world, hit);
        assertSame(packet, DoorTargeting.interactionHit(world, packet));
        var buf = PacketByteBufs.create();
        try {
            buf.writeBlockHitResult(packet);
            var decoded = buf.readBlockHitResult();
            assertEquals(OWNER, decoded.getBlockPos());
            assertEquals(OWNER, BlockPos.ofFloored(decoded.getPos()));
            assertEquals(hit.getSide(), decoded.getSide());
            assertEquals(0, decoded.getPos().add(0, rise(world.ceiling), 0).distanceTo(hit.getPos()), 1e-6);
        } finally {
            buf.release();
        }
    }

    private static final class Scene implements BlockView {
        final BlockState ceiling;
        final BlockState lamp = Oikos.LIGHTS.stream().filter(light -> light.fixture().spotlight())
                .findFirst().orElseThrow().getDefaultState();
        Scene(BlockState ceiling) { this.ceiling = ceiling; }
        public int getHeight() { return 384; }
        public int getBottomY() { return -64; }
        public BlockEntity getBlockEntity(BlockPos pos) { throw new AssertionError(); }
        public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        public BlockState getBlockState(BlockPos pos) {
            return OWNER.equals(pos) ? lamp : OWNER.up().equals(pos) ? ceiling : Blocks.AIR.getDefaultState();
        }
    }
}
