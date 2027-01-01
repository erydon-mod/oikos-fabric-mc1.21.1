package com.oliver.oikos;

import com.google.gson.JsonParser;
import com.oliver.oikos.client.DoorTargeting;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.render.model.json.JsonUnbakedModel;
import net.minecraft.fluid.FluidState;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static com.oliver.oikos.CeilingLightBlock.PART;
import static com.oliver.oikos.CeilingLightBlock.Part;
import static com.oliver.oikos.CofferedCeilingBlock.Mount;
import static com.oliver.oikos.CofferedCeilingBlock.LAYERS;
import static com.oliver.oikos.CofferedCeilingBlock.mount;
import static net.minecraft.state.property.Properties.AXIS;
import static net.minecraft.state.property.Properties.HANGING;
import static net.minecraft.util.function.BooleanBiFunction.*;
import static net.minecraft.util.math.Direction.Axis.*;
import static org.junit.jupiter.api.Assertions.*;

class CofferedCeilingTest {
    private static final BlockPos ROOF = new BlockPos(-16, 72, 15);
    private static final BlockPos LAMP = ROOF.down();

    @BeforeAll
    static void register() {
        BookshelfBlockTest.registerFurniture();
    }

    @Test
    void savedCeilingsWithoutPropertiesKeepTheOriginalFullBay() {
        var lookup = Registries.BLOCK.getReadOnlyWrapper();
        for (var block : Oikos.COFFERS) {
            var legacy = new NbtCompound();
            legacy.putString("Name", "oikos:" + block.path());
            assertEquals(8, block.getDefaultState().get(LAYERS));
            for (int i = 0; i < 2; i++) {
                if (i == 1) legacy.put("Properties", new NbtCompound());
                assertSame(block.getDefaultState(), NbtHelper.toBlockState(lookup, legacy));
                assertSame(block.getDefaultState(), BlockState.CODEC.parse(NbtOps.INSTANCE, legacy).result().orElseThrow());
            }
            for (var state : block.getStateManager().getStates()) {
                var saved = NbtHelper.fromBlockState(state);
                assertSame(state, NbtHelper.toBlockState(lookup, saved));
                assertSame(state, BlockState.CODEC.parse(NbtOps.INSTANCE, saved).result().orElseThrow());
            }
        }
    }

    @Test
    void growOnlyFromBelowAndSneakToPlaceAnAdjacentBay() {
        var air = Blocks.AIR.getDefaultState();
        for (var block : Oikos.COFFERS) {
            var held = new ItemStack(block);
            var other = new ItemStack(Oikos.COFFERS.stream().filter(b -> b != block).findFirst().orElseThrow());
            var state = block.placement(air, Direction.DOWN, held, false, false);
            for (int n = 1; n <= 8; n++) {
                assertSame(block.getDefaultState().with(LAYERS, n), state);
                var room = new Room(state, air);
                assertTrue(state.isSideSolidFullSquare(room, ROOF, Direction.UP));
                assertTrue(state.isSideSolidFullSquare(room, ROOF, Direction.DOWN));
                assertEquals(n == 8, state.isSideSolidFullSquare(room, ROOF, Direction.EAST));
                var shape = state.getOutlineShape(room, ROOF);
                assertSame(shape, state.getCollisionShape(room, ROOF));
                assertEquals(1 - n/8., shape.getMin(Y));
                assertEquals(1, shape.getMax(Y));
                var start = Vec3d.ofCenter(LAMP);
                var end = Vec3d.ofCenter(ROOF.up());
                assertEquals(ROOF.getY() + CofferedCeilingBlock.deck(n), shape.raycast(start, end, ROOF).getPos().y);
                var chain = new Room(state, Blocks.CHAIN.getDefaultState());
                assertEquals(ROOF.getY(), state.getCollisionShape(chain, ROOF).raycast(start, end, ROOF).getPos().y);
                assertEquals(CofferedCeilingBlock.deck(n), SpotlightMount.rise(state));
                var next = n == 8 ? null : state.with(LAYERS, n+1);
                for (var side : Direction.values()) {
                    assertSame(side == Direction.DOWN ? next : null, block.placement(state, side, held, true, false));
                    assertNull(block.placement(state, side, held, true, true));
                    assertNull(block.placement(state, side, held, false, true));
                    assertNull(block.placement(state, side, held, false, false));
                    assertNull(block.placement(state, side, other, true, false));
                    assertEquals(1, block.placement(air, side, held, false, true).get(LAYERS));
                    assertEquals(1, block.placement(air, side, held, false, false).get(LAYERS));
                }
                state = next;
            }
        }
    }

    @Test
    void fullCeilingsRetainTheOriginalUnobstructedRecess() {
        assertEquals(9, Oikos.COFFERS.size());
        var air = Blocks.AIR.getDefaultState();
        assertEquals(Mount.NONE, mount(air));
        assertEquals(Mount.NONE, mount(Blocks.STONE.getDefaultState()));
        for (var block : Oikos.COFFERS) {
            assertEquals(8, block.getStateManager().getStates().size());
            var state = block.getDefaultState();
            var room = new Room(state, air);
            assertFalse(state.hasBlockEntity());
            assertTrue(state.isSideSolidFullSquare(room, ROOF, Direction.UP));
            assertTrue(PictureLightBlock.supports(state, room, ROOF, Direction.DOWN));
            var recess = VoxelShapes.cuboid(.45, 0, .45, .55, 3/16., .55);
            var slab = VoxelShapes.cuboid(0, 3/16., 0, 1, 1, 1);
            for (var shape : List.of(state.getOutlineShape(room, ROOF), state.getCollisionShape(room, ROOF))) {
                assertFalse(VoxelShapes.matchesAnywhere(recess, shape, AND), "empty centre");
                assertFalse(VoxelShapes.matchesAnywhere(slab, shape, ONLY_FIRST), "solid deck");
                assertEquals(0, shape.getMin(Y), "lower rim");
                assertEquals(1, shape.getMax(Y));
            }
        }
    }

    @Test
    void onlyVerticalChainsAndHangingLanternsNeedPendantMounts() {
        var chain = Blocks.CHAIN.getDefaultState();
        assertEquals(Mount.PENDANT, mount(chain.with(AXIS, Y)));
        assertEquals(Mount.NONE, mount(chain.with(AXIS, X)));
        assertEquals(Mount.NONE, mount(chain.with(AXIS, Z)));
        for (var lantern : List.of(Blocks.LANTERN, Blocks.SOUL_LANTERN)) {
            assertEquals(Mount.PENDANT, mount(lantern.getDefaultState().with(HANGING, true)));
            assertEquals(Mount.NONE, mount(lantern.getDefaultState().with(HANGING, false)));
        }
    }

    @Test
    void fittingsSeatOnTheDeckOrBridgeTheRimWithoutWoodenConnectors() {
        var air = Blocks.AIR.getDefaultState();
        // Check every finish at full depth and the shared seat at every layer.
        for (var block : Oikos.COFFERS) for (int n = block == Oikos.COFFERS.get(0) ? 1 : 8; n <= 8; n++) {
            var ceiling = block.getDefaultState().with(LAYERS, n);
            var empty = ceiling.getOutlineShape(new Room(ceiling, air), ROOF);
            for (var light : Oikos.LIGHTS) {
                for (var state : light.getStateManager().getStates()) {
                    var room = new Room(ceiling, state);
                    assertEquals(Mount.NONE, mount(state));
                    assertSame(empty, ceiling.getOutlineShape(room, ROOF));
                    assertSame(empty, ceiling.getCollisionShape(room, ROOF));
                    var fixture = light.fixture();
                    if (fixture.mount != LightFixture.Mount.CEILING) continue;
                    var flat = new Room(Blocks.STONE.getDefaultState(), state);
                    var original = state.getOutlineShape(flat, LAMP);
                    var fitting = state.getOutlineShape(room, LAMP);
                    assertTrue(fitting.getBoundingBoxes().size() <= 50, state::toString);
                    boolean attached = !state.contains(PART) || state.get(PART) == Part.SINGLE || state.get(PART) == Part.TOP;
                    boolean bridge = !fixture.pendant() && PictureLightBlock.large(state);
                    double seat = bridge ? CofferedCeilingBlock.rim(n) : CofferedCeilingBlock.deck(n);
                    double rise = fixture.pendant() ? 0 : seat;
                    assertEquals(original.getMin(Y) + rise, fitting.getMin(Y), 1e-8);
                    assertEquals(PictureLightBlock.source(flat, LAMP, state).y + rise,
                            PictureLightBlock.source(room, LAMP, state).y, 1e-8);
                    if (!attached) {
                        assertSame(original, fitting);
                        continue;
                    }
                    assertEquals(1, original.getMax(Y));
                    assertEquals(1 + seat, fitting.getMax(Y));
                    var point = Vec3d.ofBottomCenter(ROOF).add(0, seat, 0);
                    var hit = new BlockHitResult(point, Direction.DOWN, LAMP, false);
                    var use = DoorTargeting.interactionHit(room, hit);
                    assertEquals(LAMP, use.getBlockPos());
                    assertTrue(Math.abs(use.getPos().y - LAMP.getY() - .5) < 1);
                    assertSame(use, DoorTargeting.interactionHit(room, use));
                    var raised = fitting.offset(0, -1, 0);
                    assertFalse(VoxelShapes.matchesAnywhere(empty, raised, AND), state::toString);
                    assertTrue(VoxelShapes.matchesAnywhere(empty, raised.offset(0, 1/1024., 0), AND), state::toString);
                    assertTrue(state.getStateForNeighborUpdate(Direction.UP, air, null, LAMP, ROOF).isAir());
                }
            }
        }
    }

    @Test
    void bothWoodsResolveEachProfileAndExternalMounts() throws IOException {
        for (var wood : Oikos.WOODS) for (var style : List.of("modern", "georgian", "gothic")) {
            var name = wood + "_" + style + "_coffered_ceiling";
            var id = Identifier.of("oikos", name);
            var block = Registries.BLOCK.get(id);
            assertTrue(Oikos.COFFERS.contains(block), name);
            assertSame(block, assertInstanceOf(BlockItem.class, Registries.ITEM.get(id)).getBlock());
            try (var reader = resource("/assets/oikos/blockstates/" + name + ".json")) {
                var variants = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("variants");
                assertEquals(Set.of(""), variants.keySet());
                assertEquals("oikos:block/" + name, variants.getAsJsonObject("").get("model").getAsString());
            }
            var item = read(Identifier.of("oikos", "item/" + name));
            assertTrue(item.getModelDependencies().contains(Identifier.of("oikos", "block/" + name)));
            var woodTexture = Identifier.of("oikos", "block/" + wood + "/0");
            var inlay = Identifier.of("oikos", wood.equals("oak") ? "block/walnut/0" : "block/oak/0");
            for (var mount : Mount.values()) {
                var model = read(Identifier.of("oikos", "block/" + name + mount.suffix));
                model.setParents(CofferedCeilingTest::read);
                assertFalse(model.getElements().isEmpty(), model.id);
                assertEquals(woodTexture, model.resolveSprite("particle").getTextureId(), model.id);
                var parts = model.getElements();
                assertEquals(0, parts.stream().mapToDouble(e -> e.from.y).min().orElseThrow(), model.id);
                assertEquals(mount == Mount.NONE ? 16 : 3,
                        parts.stream().mapToDouble(e -> e.to.y).max().orElseThrow(), model.id);
                for (var part : parts) for (var face : part.faces.values()) {
                    var texture = model.resolveSprite(face.textureId()).getTextureId();
                    assertEquals(face.textureId().equals("#inlay") ? inlay : woodTexture, texture, model.id);
                }
            }
        }
    }

    private static JsonUnbakedModel read(Identifier id) {
        try (var input = resource("/assets/" + id.getNamespace() + "/models/" + id.getPath() + ".json")) {
            var model = JsonUnbakedModel.deserialize(input);
            model.id = id.toString();
            return model;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static InputStreamReader resource(String path) {
        var input = CofferedCeilingTest.class.getResourceAsStream(path);
        assertNotNull(input, path);
        return new InputStreamReader(input, StandardCharsets.UTF_8);
    }

    private record Room(BlockState ceiling, BlockState lamp) implements BlockView {
        public int getBottomY() { return -64; }
        public int getHeight() { return 384; }
        public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        public BlockState getBlockState(BlockPos pos) {
            if (ROOF.equals(pos)) return ceiling;
            return LAMP.equals(pos) ? lamp : Blocks.AIR.getDefaultState();
        }
    }
}
