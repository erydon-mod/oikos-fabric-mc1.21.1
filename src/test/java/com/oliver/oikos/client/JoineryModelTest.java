package com.oliver.oikos.client;

import net.minecraft.util.Identifier;
import com.google.gson.Gson;
import com.oliver.oikos.BlindBlock;
import com.oliver.oikos.DebugStickProperties;
import com.oliver.oikos.JoineryBlock;
import com.oliver.oikos.JoineryLayoutTest;
import com.oliver.oikos.Oikos;
import net.fabricmc.fabric.impl.client.indigo.renderer.IndigoRenderer;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.SlabType;
import net.minecraft.client.render.block.BlockModels;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.util.ModelIdentifier;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.EmptyBlockView;
import net.minecraft.world.WorldAccess;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.oliver.oikos.client.BookshelfDoorPreviewTest.render;
import static com.oliver.oikos.client.BookshelfPreviewTest.SLOTS;
import static com.oliver.oikos.client.BookshelfPreviewTest.bake;
import static com.oliver.oikos.client.BookshelfPreviewTest.timberOffset;
import static com.oliver.oikos.client.BookshelfPreviewTest.withAtlas;
import static net.minecraft.block.HorizontalFacingBlock.FACING;
import static org.junit.jupiter.api.Assertions.*;

class JoineryModelTest {
    private static final BlockPos P = new BlockPos(15, 63, -16);

    @Test void allSectionsRenderWithSharedNormalsAndCorrectlySidedTrim() {
        withAtlas(atlas -> {
            var models = new OikosClient.Models(IndigoRenderer.INSTANCE);
            Oikos.JOINERY.forEach((path, block) -> {
                var fallback = bake(path, Direction.NORTH, atlas[0]);
                var icon = models.wrap(fallback, new ModelIdentifier(Identifier.of("oikos", path), "inventory"),null,id -> atlas[0]);
                assertFalse(icon.getQuads(null,null,null).isEmpty());
                for (var state : block.getStateManager().getStates()) {
                    var model = models.wrap(fallback, BlockModels.getModelId(state),null,id -> atlas[0]);
                    assertTrue(SodiumTerrain.furniture(model));
                    boolean fixed = false;
                    if (block instanceof JoineryBlock frame) {
                        assertEquals(state.contains(JoineryBlock.LAYERS) ? List.of(FACING, JoineryBlock.LAYERS)
                                : List.of(FACING), DebugStickProperties.visible(block.getStateManager().getProperties(),
                                state, EmptyBlockView.INSTANCE, P));
                        fixed = frame.index(state) >= 0;
                        if (!fixed && state != block.getDefaultState().with(FACING, state.get(FACING))) continue;
                    }
                    var left = state.get(FACING).rotateYClockwise();
                    int masks = fixed ? 1 : block instanceof JoineryBlock ? 16 : 2;
                    for (int m = 0; m < masks; m++) {
                        var wall = new HashMap<BlockPos, BlockState>();
                        wall.put(P,state);
                        if (masks == 16) {
                            if ((m & 1) != 0) wall.put(P.offset(left),state);
                            if ((m & 2) != 0) wall.put(P.offset(left.getOpposite()),state);
                            if ((m & 4) != 0) wall.put(P.up(),state);
                            if ((m & 8) != 0) wall.put(P.down(),state);
                        } else if (m == 1) wall.put(P.up(), state);
                        // ERYDON's carved relief crosses the seam. In particular,
                        // the Georgian cap and the sides of an alcove project.
                        float lip = block instanceof BlindBlock ? 0 : path.endsWith("surround") ? .03f
                                : path.contains("_arch") ? .31f : .53f;
                        int[] count = {0};
                        render(wall,P,model).forEach(q -> {
                            ++count[0];
                            assertEquals(1f,q.faceNormal().length(),.015f,state::toString);
                            for (int i=0;i<4;i++) {
                                assertTrue(q.x(i)>=-lip && q.x(i)<=1+lip && q.y(i)>=-lip && q.y(i)<=1+lip
                                        && q.z(i)>=-lip && q.z(i)<=1+lip,state::toString);
                                assertTrue(q.u(i)>=atlas[0].getMinU() && q.u(i)<=atlas[0].getMaxU()
                                        && q.v(i)>=atlas[0].getMinV() && q.v(i)<=atlas[0].getMaxV(),state::toString);
                            }
                        });
                        boolean blank = fixed ? state.getCollisionShape(EmptyBlockView.INSTANCE, P).isEmpty()
                                : masks == 2 ? m == 1 && state.get(BlindBlock.POSITION) == BlindBlock.Position.RAISED
                                : m == 15 && !path.endsWith("alcove") || m == 7 && path.contains("_arch");
                        assertEquals(blank, count[0]==0, state+" mask "+m);
                    }
                }
            });
        });
    }

    @Test void layeredArchesKeepTheirProfileAndReprojectTheGrainAtEveryDepth() throws IOException {
        var drawings = new LinkedHashMap<String,List<float[]>>();
        withAtlas(sprites -> {
            var models = new OikosClient.Models(IndigoRenderer.INSTANCE);
            for (var path : List.of("oak_gothic_arch_layer", "walnut_georgian_arch_layer", "ebony_modern_arch_layer")) {
                String wood = path.split("_")[0];
                var fallback = bake(path, Direction.NORTH, sprites[0]);
                for (var front : Direction.Type.HORIZONTAL) {
                    var cells = JoineryLayoutTest.arch(path, front);
                    for (var pos : cells.keySet()) {
                        var delta = pos.subtract(new BlockPos(-16,64,15));
                        var original = new ArrayList<float[]>();
                        for (int layers = 8; layers > 0; layers--) {
                            var state = cells.get(pos).with(JoineryBlock.LAYERS, layers);
                            cells.put(pos, state);
                            var model = models.wrap(fallback, BlockModels.getModelId(state), null, id -> {
                                var parts = id.getTextureId().getPath().split("/");
                                return sprites[timberOffset(parts[1]) + Integer.parseInt(parts[2])];
                            });
                            var terrain = new SodiumTerrain(null,pos,new SodiumTerrain.Scratch());
                            var slots = new ArrayList<Integer>();
                            terrain.preview(() -> model.getQuads(state, null, null).forEach(q ->
                                    slots.add(Math.round(q.getSprite().getMinU() * SLOTS))));
                            int[] next = {0};
                            var axis = front.getAxis() == Direction.Axis.X ? 0 : 2;
                            float anchor = front.getDirection() == Direction.AxisDirection.POSITIVE ? 0 : 1;
                            int depth = layers;
                            render(cells,pos,model).forEach(q -> {
                                int index = next[0]++;
                                int slot = slots.get(index);
                                var face = q.lightFace();
                                int dx = (int)Math.floor((q.x(0)+q.x(1)+q.x(2)+q.x(3))/4);
                                int dy = (int)Math.floor((q.y(0)+q.y(1)+q.y(2)+q.y(3))/4);
                                int dz = (int)Math.floor((q.z(0)+q.z(1)+q.z(2)+q.z(3))/4);
                                int tile = Synapheia.repeatTileIndex(pos.getX()+dx,pos.getY()+dy,pos.getZ()+dz,face);
                                boolean inlay = slot != timberOffset(wood) + tile;
                                if (inlay) {
                                    assertEquals("oak", wood);
                                    assertEquals(timberOffset(Oikos.inlayWood(wood)) + tile, slot);
                                }
                                var row = new float[22];
                                row[0] = inlay ? 1 : 0;
                                row[1] = tile;
                                for (int i=0; i<4; i++) {
                                    float u = q.u(i)*SLOTS - slot, v = q.v(i);
                                    assertEquals(Synapheia.u(face,q.x(i)-dx,q.z(i)-dz), u, .002);
                                    assertEquals(Synapheia.v(face,q.y(i)-dy,q.z(i)-dz), v, .002);
                                    int k = 2+5*i;
                                    row[k] = q.x(i); row[k+1] = q.y(i); row[k+2] = q.z(i);
                                    row[k+3] = 16*u; row[k+4] = 16*v;
                                    if (depth < 8) for (int j=0; j<3; j++) {
                                        float full = original.get(index)[k+j];
                                        float expected = j == axis ? anchor + (full - anchor)*depth/8 : full;
                                        assertEquals(expected, row[k+j], 1e-6);
                                    }
                                }
                                if (depth == 8) original.add(row.clone());
                                if (front == Direction.NORTH && (depth == 1 || depth == 3 || depth == 8)) {
                                    for (int k=2; k<22; k+=5) {
                                        row[k] += delta.getX();
                                        row[k+1] += delta.getY();
                                    }
                                    drawings.computeIfAbsent(path+"/"+depth, ignored -> new ArrayList<>()).add(row);
                                }
                            });
                            assertEquals(original.size(), next[0]);
                            assertEquals(slots.size(), next[0]);
                        }
                    }
                }
            }
        });
        assertEquals(9, drawings.size());
        Files.writeString(Path.of("arch-layers.json"),new Gson().toJson(drawings));
    }

    @Test void gothicArchHasMatchingInlaidSpandrelsOnBothFacesOnlyAboveTheOpening() {
        withAtlas(atlas -> {
            for (var wood : Oikos.WOODS) {
                // A cached tile can be the main wood in one test and the inlay in the next.
                var models = new OikosClient.Models(IndigoRenderer.INSTANCE);
                String path = wood+"_gothic_arch";
                var frame = (JoineryBlock) Oikos.JOINERY.get(path);
                var fallback = bake(path, Direction.NORTH, atlas[0]);
                for (var front : Direction.Type.HORIZONTAL) for (int column : new int[]{0,1}) {
                    // The medium corners are the two sections of a two-wide Gothic head.
                    int index = column == 0 ? 2 : 3;
                    var state = frame.getStateManager().getStates().stream()
                            .filter(s -> s.get(FACING) == front && frame.index(s) == index).findFirst().orElseThrow();
                    var model = models.wrap(fallback,BlockModels.getModelId(state),null,id -> {
                        String[] fields = id.getTextureId().getPath().split("/");
                        // Keep the inlay separate from the timber UV boundary.
                        return atlas[fields[1].equals(wood) ? 0 : 4];
                    });
                    int[] count = {0,0};
                    render(Map.of(P,state), P, model).forEach(q -> {
                        if (q.u(0) < atlas[4].getMinU()) return;
                        float depth = 64*(.5f-front.getOffsetX()*(q.x(0)-.5f)-front.getOffsetZ()*(q.z(0)-.5f));
                        assertTrue(depth < 0 || depth > 64, "The stringing sits over the timber");
                        var side = depth < 0 ? front : front.getOpposite();
                        assertEquals(side, q.lightFace());
                        count[depth < 0 ? 0 : 1]++;
                    });
                    assertTrue(count[0] >= 24, "Four carved lobes plus the inlaid diamonds");
                    assertEquals(count[0], count[1]);
                }
            }
        });
    }

    @Test void modernAlcovesCloseTheUndersideOnlyAtExposedBottomCells() {
        withAtlas(atlas -> {
            var models = new OikosClient.Models(IndigoRenderer.INSTANCE);
            var slab = Blocks.OAK_SLAB.getDefaultState();
            for (var wood : Oikos.WOODS) {
                String path = wood + "_modern_alcove";
                var fallback = bake(path, Direction.NORTH, atlas[0]);
                for (var front : Direction.Type.HORIZONTAL) {
                    for (int width = 1; width <= 3; width++) for (int height = 1; height <= 3; height++) {
                        var cells = JoineryLayoutTest.alcove(path, front, width, height);
                        int bottom = cells.keySet().stream().mapToInt(BlockPos::getY).min().orElseThrow();
                        cells.forEach((pos, state) -> {
                            var model = models.wrap(fallback, BlockModels.getModelId(state), null, id -> atlas[0]);
                            checkBase(cells, pos, model, pos.getY() == bottom);
                            if (pos.getY() != bottom) return;
                            var supported = new HashMap<>(cells);
                            supported.put(pos.down(), Blocks.STONE.getDefaultState());
                            checkBase(supported, pos, model, false);
                            supported.put(pos.down(), slab.with(Properties.SLAB_TYPE, SlabType.TOP));
                            checkBase(supported, pos, model, false);
                            supported.put(pos.down(), slab.with(Properties.SLAB_TYPE, SlabType.BOTTOM));
                            checkBase(supported, pos, model, true);
                            supported.put(pos.down(), Blocks.OAK_STAIRS.getDefaultState().with(FACING, front));
                            checkBase(supported, pos, model, true, front);
                        });
                    }
                }
            }
        });
    }

    private static void checkBase(Map<BlockPos, BlockState> cells, BlockPos pos,
                                  BakedModel model, boolean exposed) {
        checkBase(cells, pos, model, exposed, null);
    }

    private static void checkBase(Map<BlockPos, BlockState> cells, BlockPos pos,
                                  BakedModel model, boolean exposed, Direction highStep) {
        float x0 = highStep == Direction.WEST ? .5f : 0, x1 = highStep == Direction.EAST ? .5f : 1;
        float z0 = highStep == Direction.NORTH ? .5f : 0, z1 = highStep == Direction.SOUTH ? .5f : 1;
        var faces = new ArrayList<Direction>();
        render(cells, pos, model).forEach(q -> {
            if (q.y(0) != 0 || q.y(1) != 0 || q.y(2) != 0 || q.y(3) != 0) return;
            faces.add(q.lightFace());
            assertNull(q.cullFace(), "The support has already clipped the exposed area");
            int corners = 0;
            for (int i = 0; i < 4; i++) {
                assertTrue(q.x(i) == x0 || q.x(i) == x1);
                assertTrue(q.z(i) == z0 || q.z(i) == z1);
                corners |= 1 << ((q.x(i) == x1 ? 1 : 0) + (q.z(i) == z1 ? 2 : 0));
                assertEquals(Synapheia.u(q.lightFace(), q.x(i), q.z(i)), q.u(i)*SLOTS, .002);
                assertEquals(Synapheia.v(q.lightFace(), q.y(i), q.z(i)), q.v(i), .002);
            }
            assertEquals(15, corners);
            assertEquals(q.lightFace().getOffsetY(), q.faceNormal().y(), 1e-6);
        });
        assertEquals(exposed ? List.of(Direction.UP, Direction.DOWN) : List.of(), faces,
                () -> cells.get(pos) + " above " + cells.get(pos.down()));
    }

    @Test void gothicAlcovesUseTheArchInlayOnTheFrontOfEveryCrownOnly() {
        withAtlas(atlas -> {
            for (var wood : Oikos.WOODS) {
                var models = new OikosClient.Models(IndigoRenderer.INSTANCE);
                String path = wood + "_gothic_alcove";
                var frame = (JoineryBlock) Oikos.JOINERY.get(path);
                var fallback = bake(path, Direction.NORTH, atlas[0]);
                for (var front : Direction.Type.HORIZONTAL) {
                    for (int section = 0; section < frame.sections(); section++) {
                        int index = section;
                        var state = frame.getStateManager().getStates().stream()
                                .filter(s -> s.get(FACING) == front && frame.index(s) == index)
                                .findFirst().orElseThrow();
                        var model = models.wrap(fallback, BlockModels.getModelId(state), null, id ->
                                atlas[id.getTextureId().getPath().split("/")[1].equals(wood) ? 0 : 4]);
                        int[] inlays = {0};
                        render(Map.of(P,state), P, model).forEach(q -> {
                            if (q.u(0) < atlas[4].getMinU()) return;
                            assertEquals(front, q.lightFace());
                            for (int i = 0; i < 4; i++) {
                                float depth = .5f - front.getOffsetX()*(q.x(i)-.5f) - front.getOffsetZ()*(q.z(i)-.5f);
                                assertTrue(depth < 0 && depth >= -.04f);
                            }
                            inlays[0]++;
                        });
                        int expected = switch (section) {
                            case 0 -> 48;             // two small roses
                            case 2, 3, 6, 8 -> 32;   // one rose and two diamonds
                            default -> 0;
                        };
                        assertEquals(expected, inlays[0], path + " " + front + " section " + section);
                    }
                }
            }
        });
    }

    @Test void openJambInheritsTheCorrectSideFromTheLintelAndLeavesAWalkableOpening() {
        withAtlas(atlas -> {
            for (var form : List.of("arch","surround")) for (var front : Direction.Type.HORIZONTAL) {
                var block = Oikos.JOINERY.get("walnut_gothic_"+form);
                var state = block.getDefaultState().with(FACING,front);
                Map<BlockPos, BlockState> cells = new HashMap<>();
                var world = (WorldAccess) Proxy.newProxyInstance(getClass().getClassLoader(),
                        new Class<?>[]{WorldAccess.class}, (proxy, method, args) -> {
                            assertEquals("getBlockState",method.getName());
                            return cells.getOrDefault(args[0], Blocks.AIR.getDefaultState());
                        });
                var side = front.rotateYClockwise();
                cells.put(P.offset(side),state);
                for (int i=0;i<40;i++) {
                    var pos = P.down(i);
                    var current = state.getStateForNeighborUpdate(Direction.UP,state,world,pos,pos.up());
                    cells.put(pos,current);
                    if (i>0) {
                        assertEquals(JoineryBlock.LEFT | JoineryBlock.ABOVE, JoineryBlock.mask(world,pos,current));
                        var shape = current.getCollisionShape(world,pos);
                        assertFalse(shape.isEmpty());
                        assertTrue(shape.getBoundingBoxes().stream().noneMatch(box->box.contains(.5,.5,.5)));
                    }
                }
            }
        });
    }

    @Test void openSlatsSlopeDownTowardsTheFrontFromHeadrailToBottom() {
        withAtlas(atlas -> {
            var models = new OikosClient.Models(IndigoRenderer.INSTANCE);
            for (var wood : Oikos.WOODS) {
                String path = wood + "_blinds";
                var fallback = bake(path, Direction.NORTH, atlas[0]);
                for (var front : Direction.Type.HORIZONTAL) {
                    var state = Oikos.JOINERY.get(path).getDefaultState().with(FACING, front)
                            .with(BlindBlock.POSITION, BlindBlock.Position.TILTED);
                    var model = models.wrap(fallback, BlockModels.getModelId(state), null, id -> atlas[0]);
                    var run = Map.of(P, state, P.up(), state);
                    for (var pos : run.keySet()) {
                        int[] slats = {0};
                        render(run, pos, model).forEach(q -> {
                            var n = q.faceNormal();
                            if (q.lightFace() != Direction.UP || n.y() > .99f) return;
                            // Each sloping top faces forward. The flat headrail is excluded.
                            assertTrue(n.x() * front.getOffsetX() + n.z() * front.getOffsetZ() > 0);
                            slats[0]++;
                        });
                        assertEquals(pos.equals(P) ? 8 : 7, slats[0]);
                    }
                }
            }
        });
    }

    @Test void blindsHaveZeroHalfOrFullAperturesAndNeverObstructAnOpenPassage() {
        withAtlas(atlas -> {
            var world = EmptyBlockView.INSTANCE;
            for (var state : Oikos.JOINERY.get("oak_blinds").getStateManager().getStates()) {
                var position = state.get(BlindBlock.POSITION);
                int height = switch(position){case CLOSED -> 64; case TILTED -> 32; case RAISED -> 0;};
                assertEquals(height, 64 * BlindBlock.shadow(state).getBoundingBoxes().stream()
                        .mapToDouble(box -> box.maxY - box.minY).sum(), .0001);
                assertEquals(height != 64, state.getCollisionShape(world,P).isEmpty());
                assertEquals(height * 15 / 64,state.getOpacity(world,P));
                assertFalse(state.getOutlineShape(world,P).isEmpty());
            }
        });
    }

    @Test void dimmerClampsAndProvidesAnExactDefault() {
        assertEquals(25,LightingControl.fromTrack(-10));
        assertEquals(100,LightingControl.fromTrack(1/3.0));
        assertEquals(250,LightingControl.fromTrack(20));
    }
}
