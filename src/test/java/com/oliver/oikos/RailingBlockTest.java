package com.oliver.oikos;

import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.state.property.Property;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.EmptyBlockView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.oliver.oikos.RailingBlock.*;
import static org.junit.jupiter.api.Assertions.*;

class RailingBlockTest {
    private static final BlockPos START = new BlockPos(-16, 64, 15);

    @BeforeAll static void register() { BookshelfBlockTest.registerFurniture(); }

    private static BlockState railing(String metal, String style) {
        return Oikos.RAILINGS.stream().filter(r -> r.metal().equals(metal) && r.style().equals(style))
                .findFirst().orElseThrow().getDefaultState();
    }

    private static final class Grid implements BlockView, BookshelfDoorBlock.PanelAccess {
        final Map<BlockPos, BlockState> cells = new HashMap<>();
        BlockPos unavailable, denied, fail, centre;
        int reads;

        public int getBottomY() { return -64; }
        public int getHeight() { return 384; }
        public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        public FluidState getFluidState(BlockPos pos) { return state(pos).getFluidState(); }
        public BlockState getBlockState(BlockPos pos) {
            reads++;
            if (centre != null) {
                assertTrue(Math.abs(pos.getX()-centre.getX()) <= 2 && Math.abs(pos.getY()-centre.getY()) <= 2
                        && Math.abs(pos.getZ()-centre.getZ()) <= 2, pos::toString);
            }
            return state(pos);
        }
        public boolean inBounds(BlockPos pos) { return !isOutOfHeightLimit(pos); }
        public boolean loaded(BlockPos pos) { return !pos.equals(unavailable); }
        public boolean mayModify(BlockPos pos) { return !pos.equals(denied); }
        public boolean occupied(Box closing) { throw new AssertionError(); }
        public BlockState state(BlockPos pos) {
            assertTrue(loaded(pos));
            return cells.getOrDefault(pos, Blocks.AIR.getDefaultState());
        }
        public boolean set(BlockPos pos, BlockState state) {
            if (pos.equals(fail)) return false;
            cells.put(pos.toImmutable(), state);
            return true;
        }
        Layout at(BlockPos pos) {
            centre = pos;
            reads = 0;
            var result = layout(this, pos, state(pos));
            assertTrue(reads <= 96);
            centre = null;
            return result;
        }
    }

    @Test void allFinishesShareShapesAndKeepLightingIndependentOfTheWorld() {
        var room = new Grid();
        assertEquals(9, Oikos.RAILINGS.size());
        var metal = railing("iron","modern").getOutlineShape(room, START);
        var wood = railing("oak","wall").getOutlineShape(room, START);
        assertEquals(11.73734/16, wood.getBoundingBox().getLengthX(), 1e-6);
        for (var block : Oikos.RAILINGS) {
            var initial = block.getDefaultState();
            assertEquals(Spacing.EVERY_4, initial.get(SPACING));
            assertEquals(Profile.FLAT, initial.get(PROFILE));
            assertSame(block.timber() ? wood : metal, initial.getCollisionShape(room, START));
            assertEquals(List.of(SPACING), DebugStickProperties.visible(
                    block.getStateManager().getProperties(), initial, room, START));
            assertEquals(336, block.getStateManager().getStates().size());
            room.reads = 0;
            for (var state : block.getStateManager().getStates()) {
                boolean water = state.get(WATERLOGGED);
                // As in PolishedWoodTest, the test registry is populated after
                // vanilla bootstraps its fluid cache. Exercise the owning block.
                assertEquals(water, block.getFluidState(state).isOf(Fluids.WATER));
                assertEquals(!water, state.isTransparent(room, START));
                assertEquals(water ? 1 : 0, state.getOpacity(room, START));
                for (var side : Direction.values()) assertTrue(state.getCullingFace(room, START, side).isEmpty());
                for (var mirror : BlockMirror.values()) assertSame(state, state.mirror(mirror).mirror(mirror));
                var turned = state.rotate(BlockRotation.CLOCKWISE_90);
                assertSame(state, turned.rotate(BlockRotation.COUNTERCLOCKWISE_90));
                var front = state.get(PROFILE).uphill();
                if (front != null) assertEquals(front.rotateYClockwise(), turned.get(PROFILE).uphill());
            }
            assertEquals(0, room.reads);
        }
    }

    @Test void timberWallsJoinAllWoodsAndFollowTheOriginalFlightTransitions() {
        var woods = List.of(railing("oak","wall"), railing("walnut","wall"), railing("ebony","wall"));
        for (int i = 0; i < 16; i++) {
            var room = new Grid();
            var next = START.add(dx(i),0,dz(i));
            room.set(START, woods.get(i%3));
            room.set(next, woods.get((i+1)%3));
            room.set(next.up(), woods.get((i+2)%3));
            assertEquals(1 << i, room.at(START).arms());
            assertEquals(1 << (i^2), room.at(next).arms());
            assertTrue(editSpacing(room, START, Spacing.NONE));
            assertFalse(room.at(next.up()).pier());
            room.set(next, railing("iron","georgian"));
            assertEquals(0, room.at(START).arms());
        }
        for (int arm = 0; arm < 4; arm++) for (boolean shallow : List.of(true,false)) {
            var room = new Grid();
            var side = Direction.fromHorizontal(arm ^ 2);
            var route = new ArrayList<BlockPos>();
            route.add(START);
            room.set(START, woods.get(0));
            for (int i=0;i<6;i++) {
                var pos = START.offset(side,i+1).up(1+(shallow?i/2:i));
                route.add(pos);
                var profile = Profile.slope(shallow ? i%2 == 0 ? 6 : 2 : 4, side);
                room.set(pos, woods.get(i%3).with(PROFILE,profile));
            }
            var end = route.get(6).offset(side);
            room.set(end, woods.get(2));
            route.add(end);
            for(int i=0;i<7;i++) {
                int grade = shallow ? i<5 ? 4 : 0 : i<6 ? 8 : 0;
                var section = room.at(route.get(i));
                assertEquals(grade, section.rise(arm));
                assertEquals(-grade, room.at(route.get(i+1)).rise(arm^2));
                if (shallow && i>=1 && i<5) assertEquals(i%2==1?-2:2, section.base());
                if (shallow && i==6) assertFalse(section.pier());
            }
        }
    }

    @Test void allSixteenDirectionsMeetAtOneMidpointIncludingAcrossChunkBoundaries() {
        for (var style : List.of("modern", "georgian", "gothic")) for (int arm = 0; arm < 16; arm++) {
            var room = new Grid();
            var a = railing("bronze", style);
            var b = railing("iron", style);
            var end = START.add(dx(arm), 0, dz(arm));
            room.set(START, a);
            room.set(end, b);
            assertEquals(1 << arm, room.at(START).arms());
            assertEquals(1 << (arm ^ 2), room.at(end).arms());
            assertEquals(-dx(arm), dx(arm ^ 2));
            assertEquals(-dz(arm), dz(arm ^ 2));
            var mid = Vec3d.ofCenter(START).lerp(Vec3d.ofCenter(end), .5);
            var seam = new Box(mid, mid).expand(.01);
            for (var p : List.of(START, end)) {
                var shape = room.state(p).getCollisionShape(room, p);
                assertTrue(shape.getBoundingBoxes().stream().anyMatch(box -> box.offset(p).intersects(seam)));
                assertSame(shape, room.state(p).getOutlineShape(room, p));
            }
            if (arm < 4) continue;
            var first = START.add(dx(arm & 3), 0, dz(arm & 3));
            var second = end.add(-dx(arm & 3), 0, -dz(arm & 3));
            for (var gap : List.of(first, second)) {
                room.set(gap, Blocks.STONE.getDefaultState());
                assertEquals(0, room.at(START).arms() & (1 << arm));
                assertEquals(0, room.at(end).arms() & (1 << (arm ^ 2)));
                room.set(gap, Blocks.WATER.getDefaultState());
                assertEquals(1 << arm, room.at(START).arms());
            }
            room.cells.remove(end);
            assertEquals(0, room.at(START).arms());
        }
    }

    @Test void shortLinksWinAndAdjacentMasonryOnlyTerminatesOpenEnds() {
        var room = new Grid();
        var rail = railing("iron", "modern");
        room.set(START, rail);
        room.set(START.north(), rail);
        room.set(START.north().east(), rail);
        room.set(START.north(2).east(), rail);
        assertEquals(1, room.at(START).arms());
        room.set(START.east(), Blocks.STONE.getDefaultState());
        room.set(START.south(), Blocks.STONE.getDefaultState());
        assertEquals(5, room.at(START).arms());
        room.set(START.west(), rail);
        assertEquals(9, room.at(START).arms());
        room.set(START.east(), rail);
        assertEquals(11, room.at(START).arms());
        room.set(START.south(), rail);
        assertEquals(15, room.at(START).arms());
        room.set(START.north(), railing("bronze", "gothic"));
        assertEquals(14, room.at(START).arms());
        assertEquals(0, room.at(START.north()).arms());
    }

    @Test void stackedStepsShareOnlyTheMatchingArmsAndStayInsideTheMeshBorder() {
        var room = new Grid();
        var rail = railing("iron", "gothic");
        for (int y = 0; y < 12; y++) {
            room.set(START.up(y), rail);
            room.set(START.east().up(y), railing("bronze", "gothic"));
            if (y < 6) room.set(START.west().up(y), rail);
        }
        assertTrue(room.at(START).bottom());
        assertFalse(room.at(START).top());
        assertTrue(room.at(START.up(11)).top());
        assertEquals(10, room.at(START).above());
        var step = room.at(START.up(5));
        assertEquals(10, step.arms());
        assertEquals(10, step.below());
        assertEquals(2, step.above());
        assertFalse(step.top() || step.bottom());
        room.set(START.up(6), railing("iron", "modern"));
        assertEquals(0, room.at(START.up(5)).above());
        assertFalse(room.at(START.up(5)).top());
    }

    @Test void shallowAndSteepFlightsMeetBothLandingsAndContinueInTallStacks() {
        for (int arm = 0; arm < 4; arm++) for (boolean steep : List.of(false, true)) {
            var room = new Grid();
            var rail = railing("bronze", "georgian");
            var side = Direction.fromHorizontal(arm ^ 2);
            var supports = steep ? List.of("stairs", "stairs", "stairs")
                    : List.of("stairs_shallow_bottom", "stairs_shallow_top", "stairs_shallow_bottom", "stairs_shallow_top");
            var route = new ArrayList<BlockPos>();
            route.add(START);
            room.set(START.down(), Blocks.STONE.getDefaultState());
            for (int i = 0; i < supports.size(); i++) {
                var pos = START.offset(side, i+1).up(1 + (steep ? i : i/2));
                route.add(pos);
                room.set(pos.down(), Oikos.POLISHED.get("oak_polished_" + supports.get(i))
                        .getDefaultState().with(Properties.HORIZONTAL_FACING, side));
            }
            var end = route.get(route.size()-1).offset(side);
            route.add(end);
            room.set(end.down(), Blocks.STONE.getDefaultState());
            for (int level = 0; level < 5; level++) {
                for (var pos : route) room.set(pos.up(level), supported(rail, room.state(pos.up(level).down())));
            }
            for (int level = 0; level < 5; level++) for (int i = 1; i < route.size(); i++) {
                var a = route.get(i-1).up(level);
                var b = route.get(i).up(level);
                var lower = room.at(a);
                var upper = room.at(b);
                int rise = (steep ? 4 : 2) * (i == 1 || i == route.size()-1 ? 1 : 2);
                assertTrue((lower.arms() & 1 << arm) != 0);
                assertTrue((upper.arms() & 1 << (arm ^ 2)) != 0);
                assertEquals(rise, lower.rise(arm));
                assertEquals(-rise, upper.rise(arm ^ 2));
                assertEquals(8*a.getY()+lower.base()+rise, 8*b.getY()+upper.base());
                if (level < 4) assertTrue((lower.above() & 1 << arm) != 0);
            }
        }
    }

    @Test void stackedSlabFlightsChooseReciprocalPartnersOnBothSidesOfEachHalfStep() {
        var rail = railing("iron", "modern");
        var slab = Blocks.STONE_SLAB.getDefaultState().with(Properties.SLAB_TYPE, SlabType.BOTTOM);
        for (int arm = 0; arm < 4; arm++) {
            var room = new Grid();
            var side = Direction.fromHorizontal(arm ^ 2);
            var mid = START.offset(side).up();
            var end = mid.offset(side);
            room.set(mid.down(), slab);
            for (int row = 0; row < 8; row++) for (var p : List.of(START, mid, end)) {
                room.set(p.up(row), supported(rail, room.state(p.up(row).down())));
            }
            for (int row = 0; row < 8; row++) {
                assertEquals(4, room.at(START.up(row)).rise(arm));
                assertEquals(-4, room.at(mid.up(row)).rise(arm ^ 2));
                assertEquals(4, room.at(mid.up(row)).rise(arm));
                assertEquals(-4, room.at(end.up(row)).rise(arm ^ 2));
            }
        }
        // Stack parity must never split ordinary level runs.
        for (int arm = 0; arm < 16; arm++) {
            var room = new Grid();
            var other = START.add(dx(arm), 0, dz(arm));
            room.set(START.down(), rail);
            room.set(START, supported(rail, rail));
            room.set(other, rail);
            assertEquals(1 << arm, room.at(START).arms());
            assertEquals(1 << (arm ^ 2), room.at(other).arms());
        }
    }

    @Test void aStackBesideAStairCannotReachTheSameSideOfALandingTwice() {
        var rail = railing("bronze", "modern");
        var room = new Grid();
        room.set(START, rail);
        room.set(START.up(), supported(rail, rail));
        var upper = START.up().east();
        room.set(upper, rail.with(PROFILE, Profile.STEEP_NORTH));
        assertEquals(0, room.at(START).arms());
        assertEquals(2, room.at(START.up()).arms());
        assertEquals(-4, room.at(START.up()).rise(1));
        assertEquals(4, room.at(upper).rise(3));
    }

    @Test void slabsLandingsAndSupportChangesKeepTheWholeColumnSeated() {
        var rail = railing("bronze", "gothic");
        var slab = Blocks.SMOOTH_STONE_SLAB.getDefaultState().with(Properties.SLAB_TYPE, SlabType.BOTTOM);
        var room = new Grid();
        room.set(START, rail);
        room.set(START.east().up(), supported(rail, slab));
        room.set(START.east(2).up(), rail);
        assertEquals(4, room.at(START).rise(1));
        assertEquals(-4, room.at(START.east().up()).rise(3));
        assertEquals(4, room.at(START.east().up()).rise(1));
        assertEquals(-4, room.at(START.east(2).up()).rise(3));
        var stairs = Blocks.STONE_STAIRS.getDefaultState().with(Properties.HORIZONTAL_FACING, Direction.NORTH);
        assertEquals(Profile.FLAT, support(stairs.with(Properties.BLOCK_HALF, BlockHalf.TOP)));
        var below = stairs;
        for (int y = 0; y < 7; y++) {
            below = rail.getStateForNeighborUpdate(Direction.DOWN, below, null, START.up(y), START.up(y-1));
            assertEquals(Profile.STEEP_NORTH, below.get(PROFILE));
        }
        assertEquals(Profile.FLAT, supported(below, Blocks.AIR.getDefaultState()).get(PROFILE));
        var step = new Grid();
        step.set(START, supported(rail, slab));
        var shape = step.state(START).getOutlineShape(step, START);
        assertEquals(-.5, shape.getMin(Direction.Axis.Y));
        assertEquals(.5, shape.getMax(Direction.Axis.Y));
        assertNotNull(shape.raycast(Vec3d.ofCenter(START).add(-1,-.75,0), Vec3d.ofCenter(START).add(1,-.75,0), START));
    }

    private static BlockState layer(int count) {
        return Oikos.POLISHED.get("oak_polished_layer").getDefaultState().with(Properties.LAYERS,count);
    }

    // Mirror the optional blocks' actual state and shape contracts, without
    // requiring any of those mods on the test classpath.
    private static BlockState fixture(String id, Function<BlockState,VoxelShape> shape, Property<?>... fields) {
        var block = new Block(AbstractBlock.Settings.create().nonOpaque().dynamicBounds()) {
            @Override protected void appendProperties(StateManager.Builder<Block,BlockState> b) {
                b.add(fields);
            }
            @Override public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
                assertSame(EmptyBlockView.INSTANCE,world);
                return shape.apply(state);
            }
        };
        return Registry.register(Registries.BLOCK, Identifier.of(id), block).getDefaultState();
    }

    @Test void lawnConquestLayersAndAdjustableSlabsUseTheirActualSurface() {
        Function<BlockState,VoxelShape> surface = s -> Block.createCuboidShape(0,0,0,16,2*s.get(Properties.LAYERS),16);
        var lawn = fixture("botanikos:test_mowed_lawn_layer", surface,
                Properties.LAYERS, Properties.HORIZONTAL_FACING, Properties.WATERLOGGED);
        var soil = fixture("conquest:test_ash_layer", surface, Properties.LAYERS, Properties.WATERLOGGED);
        var slab = fixture("conquest:test_andesite_slab", surface, Properties.LAYERS, Properties.SLAB_TYPE);
        var settings = IntProperty.of("layer",1,4);
        int[] eighths = {1,2,4,6};
        var timber = fixture("conquest:test_acacia_log_slab", s ->
                Block.createCuboidShape(0,0,0,16,2*eighths[s.get(settings)-1],16),settings,Properties.SLAB_TYPE);
        var height = IntProperty.of("height",1,8);
        var custom = fixture("example:test_earth", s ->
                Block.createCuboidShape(0,0,0,16,2*s.get(height),16),height);
        var levels = IntProperty.of("depth_step",0,7);
        var unnamed = fixture("example:test_terrain", s ->
                Block.createCuboidShape(0,0,0,16,2*(1+s.get(levels)),16),levels);
        var uneven = fixture("example:test_corners", s -> VoxelShapes.union(
                Block.createCuboidShape(0,0,0,8,4,8), Block.createCuboidShape(8,0,8,16,4,16)),levels);
        assertEquals(Profile.FLAT, support(uneven));
        var wall = fixture("example:test_cladding", s ->
                Block.createCuboidShape(0,0,0,16,16,2*s.get(Properties.LAYERS)),Properties.LAYERS);
        for (int i=1;i<=8;i++) {
            var seat = support(layer(i));
            for (var front : Direction.Type.HORIZONTAL) {
                var state = lawn.with(Properties.HORIZONTAL_FACING,front).with(Properties.LAYERS,i);
                assertEquals(seat,support(state.with(WATERLOGGED,true)));
                assertEquals(seat,support(state.with(WATERLOGGED,false)));
            }
            assertEquals(seat,support(Blocks.SNOW.getDefaultState().with(Properties.LAYERS,i)));
            assertEquals(seat,support(soil.with(Properties.LAYERS,i)));
            assertEquals(seat,support(custom.with(height,i)));
            assertEquals(seat,support(unnamed.with(levels,i-1)));
            assertEquals(Profile.FLAT,support(wall.with(Properties.LAYERS,i)));
            for (var type : SlabType.values()) {
                var state = slab.with(Properties.SLAB_TYPE,type).with(Properties.LAYERS,i);
                assertEquals(type == SlabType.BOTTOM ? seat : Profile.FLAT,support(state));
                if (i > 4) continue;
                var wood = timber.with(Properties.SLAB_TYPE,type).with(settings,i);
                assertEquals(type == SlabType.BOTTOM ? support(layer(eighths[i-1])) : Profile.FLAT,support(wood));
            }
        }
    }

    @Test void uprightColumnEndsReachTheShaftAndDoNotJoinTheSpacingCluster() {
        Function<BlockState,VoxelShape> shaft = s -> Block.createCuboidShape(4,0,4,12,16,12);
        var square = fixture("erydon:test_column_square",shaft);
        var circular = fixture("erydon:test_aged_column_circular",shaft);
        var gothic = fixture("erydon:test_column_gothic",shaft);
        var entasis = fixture("daedalon:test_entasis_column",shaft);
        var narrow = fixture("conquest:test_acacia_log_pillar",s ->
                Block.createCuboidShape(7,0,7,9,16,9), Properties.AXIS).with(Properties.AXIS,Direction.Axis.Y);
        var excluded = List.of(fixture("erydon:test_column_circular_double",shaft),
                fixture("erydon:test_column_circular_pilaster",shaft),narrow.with(Properties.AXIS,Direction.Axis.X));
        var rail = railing("iron","gothic").with(SPACING,Spacing.NONE);
        for (int arm=0;arm<4;arm++) {
            var side = Direction.fromHorizontal(arm ^ 2);
            var end = START.offset(side);
            var room = new Grid();
            room.set(START,rail);
            for (var other : excluded) {
                room.set(end,other);
                assertEquals(0,room.at(START).arms());
            }
            for (var column : List.of(square,circular,gothic,entasis,narrow)) {
                room.set(end,column);
                var layout = room.at(START);
                int extra = column == narrow ? 2 : 0;
                assertEquals(1<<arm,layout.arms());
                assertEquals(1<<arm,layout.columns());
                assertEquals(extra,layout.extension(arm));
                assertFalse(layout.pier());
                var shape = rail.getCollisionShape(room,START);
                double reach = side.getDirection() == Direction.AxisDirection.POSITIVE
                        ? shape.getMax(side.getAxis())-1 : -shape.getMin(side.getAxis());
                assertEquals((5+extra)/16., reach, 1e-8);
            }
            room.set(START.up(),supported(rail,rail));
            room.set(end.up(),narrow);
            assertEquals(1<<arm,room.at(START).above());
            room.set(end.up(),gothic);
            assertEquals(0,room.at(START).above());
            assertEquals(0,room.at(START.up()).below());
            room.cells.remove(START.up());
            room.cells.remove(end.up());
            room.set(START,rail.with(PROFILE,Profile.slope(4,side.getOpposite())));
            assertEquals(1<<arm,room.at(START).columns());
            assertEquals(0,room.at(START).rise(arm));
            room.cells.remove(end);
            room.set(end.down(),gothic);
            room.set(START,supported(rail,layer(2)));
            assertEquals(1<<arm,room.at(START).columns());
            assertTrue(editSpacing(room,START,Spacing.EVERY_2));
            assertSame(gothic,room.state(end.down()));
            room.cells.remove(end.down());
            assertEquals(0,room.at(START).columns());
            room.set(START,rail);
            room.set(end,gothic);
            var diagonal = START.add(dx(arm+4),0,dz(arm+4));
            room.set(diagonal,rail);
            assertEquals(1<<(arm+4),room.at(START).arms());
            assertEquals(1<<((arm+4)^2),room.at(diagonal).arms());
            assertEquals(0,room.at(START).columns());
        }
    }

    @Test void actualLayersAndErydonCompatibleStatesTransferEverySeatToTheWholeColumn() {
        // ERYDON declares its own equally named properties. Exercise that
        // contract and its optional multiface block without a hard dependency.
        var count = IntProperty.of("layers",1,8);
        var top = BooleanProperty.of("top");
        var floor = new Block(AbstractBlock.Settings.create()) {
            @Override protected void appendProperties(StateManager.Builder<Block,BlockState> b) {
                b.add(count, top);
            }
        }.getDefaultState().with(top,false);
        var veneer = new Block(AbstractBlock.Settings.create()) {
            @Override protected void appendProperties(StateManager.Builder<Block,BlockState> b) {
                b.add(count, Properties.DOWN, Properties.UP, Properties.WEST, Properties.EAST, Properties.NORTH, Properties.SOUTH);
            }
        }.getDefaultState().with(Properties.DOWN,true).with(Properties.UP,false).with(Properties.NORTH,false)
                .with(Properties.EAST,false).with(Properties.SOUTH,false).with(Properties.WEST,false);
        var rail = railing("bronze","modern").with(SPACING,Spacing.EVERY_3);
        var room = new Grid();
        for (int n : List.of(1,2,3,4,5,6,7,8,6,5,1)) {
            var surface = layer(n);
            assertEquals(8-n, support(surface).drop);
            assertEquals(support(surface), support(floor.with(count,n)));
            assertEquals(support(surface), support(veneer.with(count,n)));
            assertEquals(Profile.FLAT, support(veneer.with(count,n).with(Properties.EAST,true)));
            assertEquals(Profile.FLAT, support(floor.with(count,n).with(top,true)));
            assertEquals(Profile.FLAT, support(surface.with(WoodLayerBlock.TOP,true)));
            room.set(START.down(),surface);
            for (int y=0;y<9;y++) {
                var pos = START.up(y);
                var old = room.cells.getOrDefault(pos,rail);
                var state = old.getStateForNeighborUpdate(Direction.DOWN,room.state(pos.down()),null,pos,pos.down());
                room.set(pos,state);
                assertEquals(Spacing.EVERY_3, state.get(SPACING));
                assertEquals(y%2 == 1, state.get(PROFILE).odd());
                assertEquals(n-8, room.at(pos).base());
                var shape = state.getCollisionShape(room,pos);
                assertEquals(n/8.-1, shape.getMin(Direction.Axis.Y));
                assertEquals(n/8., shape.getMax(Direction.Axis.Y));
            }
        }
        assertSame(Profile.FLAT, support(Oikos.POLISHED.get("oak_polished_layer_vertical").getDefaultState()));
    }

    @Test void allPairsOfEighthsJoinInBothDirectionsOnStraightDiagonalAndObliqueRuns() {
        for (int arm=0; arm<16; arm++) for (int a=1; a<=8; a++) for (int b=1; b<=8; b++) {
            var rail = railing("iron", List.of("modern","gothic","georgian").get((a+b+arm)%3));
            var other = START.add(dx(arm),0,dz(arm));
            var room = new Grid();
            room.set(START.down(),layer(a));
            room.set(other.down(),layer(b));
            for (int i=0;i<3;i++) for (var p : List.of(START,other)) {
                room.set(p.up(i),supported(rail,room.state(p.up(i-1))));
            }
            for (int i=0;i<3;i++) {
                var from = room.at(START.up(i));
                var to = room.at(other.up(i));
                assertEquals(1<<arm, from.arms());
                assertEquals(1<<(arm^2), to.arms());
                assertEquals(b-a, from.rise(arm));
                assertEquals(a-b, to.rise(arm^2));
                assertEquals(from.base()+from.rise(arm), to.base());
                assertEquals(i==0?0:from.arms(), from.below());
                assertEquals(i==2?0:to.arms(), to.above());
            }
            if (arm == 1) {
                var mid = Vec3d.ofCenter(START).add(.5, (a+b)/16.-1, 0);
                var seam = new Box(mid,mid).expand(.001);
                for (var p : List.of(START,other)) {
                    var shape = room.state(p).getCollisionShape(room,p);
                    assertTrue(shape.getBoundingBoxes().stream().anyMatch(box -> box.offset(p).intersects(seam)));
                }
            }
        }
    }

    @Test void theRunContinuesAcrossTheEighthLayerAndWrapsOntoTheNextRow() {
        for (int arm=0;arm<4;arm++) for (int a=2;a<=8;a++) for (int b=1;b<a;b++) {
            var room = new Grid();
            var rail = railing("bronze","gothic");
            var top = START.add(dx(arm),1,dz(arm));
            room.set(START.down(),layer(a));
            room.set(top.down(),layer(b));
            for (int i=0;i<4;i++) for (var p : List.of(START,top)) {
                room.set(p.up(i), supported(rail,room.state(p.up(i-1))));
            }
            for (int i=0;i<4;i++) {
                var from = room.at(START.up(i));
                var to = room.at(top.up(i));
                assertEquals(8-a+b, from.rise(arm));
                assertEquals(a-b-8, to.rise(arm^2));
                assertEquals(i==3?0:from.arms(), from.above());
                assertEquals(i==0?0:to.arms(), to.below());
            }
            assertTrue(editSpacing(room, START, Spacing.EVERY_5));
            assertEquals(Spacing.EVERY_5, room.state(top.up(3)).get(SPACING));
        }
    }

    @Test void spacingEditsRefitOldLawnRunsFromTheBaseUpAndRollBackTheHeightsOnFailure() {
        var room = new Grid();
        var lawn = fixture("botanikos:older_lawn_layer", s ->
                Block.createCuboidShape(0,0,0,16,2*s.get(Properties.LAYERS),16),
                Properties.LAYERS, Properties.HORIZONTAL_FACING);
        var rail = railing("iron", "georgian").with(WATERLOGGED, true);
        for (int x = 0; x < 8; x++) {
            var base = START.east(x);
            room.set(base.down(), lawn.with(Properties.LAYERS, x+1));
            room.set(base, rail);
            room.set(base.up(), supported(rail, rail));
        }
        var old = Map.copyOf(room.cells);
        room.fail = START.up().east(4);
        assertFalse(editSpacing(room, START.up(), Spacing.EVERY_2));
        assertEquals(old, room.cells);
        room.fail = null;
        assertTrue(editSpacing(room, START.up(), Spacing.EVERY_2));
        for (int x = 0; x < 8; x++) for (int y = 0; y < 2; y++) {
            var pos = START.east(x).up(y);
            assertEquals(x-7, room.at(pos).base());
            assertEquals(Spacing.EVERY_2, room.state(pos).get(SPACING));
            assertTrue(room.state(pos).get(WATERLOGGED));
        }
    }

    @Test void allSixSpacingSettingsChangeAcrossAnEntireBranchedRunOrRollBack() {
        var room = new Grid();
        var rail = railing("iron", "georgian");
        var bronze = railing("bronze", "georgian").with(WATERLOGGED, true);
        for (int i = 0; i < 18; i++) room.set(START.east(i), rail);
        room.set(START.up(), bronze);
        room.set(START.north(2).west(), bronze);
        var end = START.north(2).west().north().west();
        room.set(end, rail);
        for (var spacing : Spacing.values()) {
            assertTrue(editSpacing(room, START.east(12), spacing));
            for (var state : room.cells.values()) assertEquals(spacing, state.get(SPACING));
            assertTrue(room.state(START.up()).get(WATERLOGGED));
            for (int i = 1; i < 17; i++) {
                var at = START.east(i);
                assertEquals(spacing.interval > 0 && at.getX() % spacing.interval == 0, room.at(at).pier());
            }
            assertEquals(spacing != Spacing.NONE, room.at(START).pier());
        }
        var original = Map.copyOf(room.cells);
        room.denied = end;
        assertFalse(editSpacing(room, START.east(4), Spacing.EVERY_3));
        assertEquals(original, room.cells);
        room.denied = null;
        room.unavailable = end;
        assertFalse(editSpacing(room, START.east(4), Spacing.EVERY_3));
        assertEquals(original, room.cells);
        room.unavailable = null;
        room.fail = end;
        assertFalse(editSpacing(room, START.east(4), Spacing.EVERY_3));
        assertEquals(original, room.cells);
    }
}
