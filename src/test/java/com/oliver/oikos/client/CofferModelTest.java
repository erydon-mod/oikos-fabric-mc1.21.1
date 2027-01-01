package com.oliver.oikos.client;

import com.google.gson.Gson;
import com.oliver.oikos.CofferedCeilingBlock;
import com.oliver.oikos.LightFixture;
import com.oliver.oikos.Oikos;
import net.fabricmc.fabric.impl.client.indigo.renderer.IndigoRenderer;
import net.minecraft.block.Blocks;
import net.minecraft.client.render.block.BlockModels;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.Baker;
import net.minecraft.client.render.model.ModelBakeSettings;
import net.minecraft.client.render.model.UnbakedModel;
import net.minecraft.client.texture.Sprite;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockRenderView;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.oliver.oikos.client.BookshelfDoorPreviewTest.render;
import static com.oliver.oikos.client.BookshelfPreviewTest.*;
import static org.junit.jupiter.api.Assertions.*;

class CofferModelTest {
    private static final BlockPos P = new BlockPos(15, 64, -16);

    @Test void allLayerDepthsUseTheSameBoardsAndKeepTheGrainAtTheCeiling() throws IOException {
        var scenes = new LinkedHashMap<String,List<float[]>>();
        withAtlas(sprites -> {
            var models = new OikosClient.Models(IndigoRenderer.INSTANCE);
            Function<String, Sprite> lookup = path -> {
                String[] parts = path.split("/");
                return sprites[timberOffset(parts[1]) + Integer.parseInt(parts[2])];
            };
            Baker baker = new Baker() {
                public UnbakedModel getOrLoadModel(Identifier id) { throw new AssertionError(id); }
                public BakedModel bake(Identifier id, ModelBakeSettings rotation) {
                    return BookshelfPreviewTest.bake(id.getPath().substring(6), Direction.NORTH, sprites[0], lookup);
                }
            };
            for (var coffer : Oikos.COFFERS) {
                var fallback = bake(coffer.path(), Direction.NORTH, sprites[0], lookup);
                BakedModel first = null;
                for (int n = 1; n <= 8; n++) {
                    var state = coffer.getDefaultState().with(CofferedCeilingBlock.LAYERS, n);
                    var model = models.wrap(fallback, BlockModels.getModelId(state), baker, id -> lookup.apply(id.getTextureId().getPath()));
                    if (first == null) first = model;
                    assertSame(first, model);
                    for (var below : List.of(Blocks.AIR.getDefaultState(), Blocks.CHAIN.getDefaultState())) {
                        var cells = Map.of(P,state,P.down(),below);
                        var world = (BlockRenderView) Proxy.newProxyInstance(getClass().getClassLoader(),
                                new Class<?>[]{BlockRenderView.class}, (proxy, method, args) -> cells.getOrDefault(args[0], Blocks.AIR.getDefaultState()));
                        var shadow = PictureLighting.shadows(world, Vec3d.of(P), Direction.NORTH,
                                LightFixture.GEORGIAN_PENDANT, new Box(P), .5).data();
                        assertEquals(PictureLighting.pack(CofferedCeilingBlock.deck(n), 1), shadow.m20());
                        var quads = new ArrayList<BakedQuad>();
                        new SodiumTerrain(world, P).preview(() -> quads.addAll(model.getQuads(state,null,null)));
                        var drawing = new ArrayList<float[]>();
                        double[] bounds = {1, 0};
                        render(cells, P, model).forEach(q -> {
                            var baked = quads.get(drawing.size());
                            var face = baked.getFace();
                            int tile = Synapheia.repeatTileIndex(P.getX(),P.getY(),P.getZ(),face);
                            int slot = Math.round(baked.getSprite().getMinU() * SLOTS);
                            boolean inlay = slot != timberOffset(coffer.wood()) + tile;
                            if (inlay) assertEquals(timberOffset(Oikos.inlayWood(coffer.wood())) + tile, slot);
                            var row = new float[22];
                            row[0] = inlay ? 1 : 0;
                            row[1] = tile;
                            for (int i=0; i<4; i++) {
                                float u = q.u(i)*SLOTS - slot, v = q.v(i);
                                assertTrue(u >= 0 && u <= 1 && v >= 0 && v <= 1, () -> "UV " + u + " " + v + " " + coffer.path());
                                assertEquals(q.y(i), Float.intBitsToFloat(baked.getVertexData()[i*8+1]));
                                bounds[0] = Math.min(bounds[0], q.y(i));
                                bounds[1] = Math.max(bounds[1], q.y(i));
                                int k = 2+5*i;
                                row[k] = q.x(i); row[k+1] = q.y(i); row[k+2] = q.z(i);
                                row[k+3] = 16*u; row[k+4] = 16*v;
                            }
                            drawing.add(row);
                        });
                        assertEquals(drawing.size(), quads.size());
                        assertEquals(below.isAir() ? CofferedCeilingBlock.rim(n) : 0, bounds[0]);
                        assertEquals(1, bounds[1]);
                        if (below.isAir() && (n == 1 || n == 3 || n == 8)) scenes.put(coffer.path()+"/"+n, drawing);
                    }
                }
            }
        });
        Files.writeString(Path.of("coffer-layers.json"), new Gson().toJson(scenes));
    }
}
