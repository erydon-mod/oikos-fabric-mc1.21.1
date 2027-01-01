package com.oliver.oikos.client;

import com.oliver.oikos.BookshelfDoorBlock;
import net.fabricmc.fabric.impl.client.indigo.renderer.IndigoRenderer;
import net.minecraft.block.HorizontalFacingBlock;
import net.minecraft.client.render.block.BlockModels;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.Baker;
import net.minecraft.client.render.model.ModelBakeSettings;
import net.minecraft.client.render.model.UnbakedModel;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.SpriteIdentifier;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.oliver.oikos.client.BookshelfPreviewTest.*;
import static org.junit.jupiter.api.Assertions.*;

class OikosClientTest {
    @Test
    void aSingleReloadSharesWoodAndBookBanksWithoutCrossingBindings() {
        withAtlas(sprites -> {
            var models = new OikosClient.Models(IndigoRenderer.INSTANCE);
            var tiles = new HashSet<Identifier>();
            Function<SpriteIdentifier, Sprite> textures = texture -> {
                Identifier id = texture.getTextureId();
                assertTrue(tiles.add(id), "loaded wood tile twice: " + id);
                return sprites[List.of("walnut", "oak", "ebony").indexOf(id.getPath().split("/")[1])];
            };
            var baked = new HashSet<List<?>>();
            Baker baker = new Baker() {
                public UnbakedModel getOrLoadModel(Identifier id) {
                    throw new AssertionError(id);
                }

                public BakedModel bake(Identifier id, ModelBakeSettings rotation) {
                    assertEquals("oikos", id.getNamespace());
                    assertTrue(baked.add(List.of(id, rotation)), "duplicate bake: " + id);
                    String path = id.getPath().substring("block/".length());
                    int slot = path.equals("door_pull") ? BRASS : path.startsWith("alum_tawed/")
                            ? BOOKS + Binding.ALUM_TAWED.offset : BOOKS;
                    for (var face : Direction.Type.HORIZONTAL) {
                        if (OikosClient.rotation(face) == rotation) {
                            return BookshelfPreviewTest.bake(path, face, sprites[slot]);
                        }
                    }
                    throw new AssertionError(rotation);
                }
            };
            for (var wood : List.of("walnut", "oak", "ebony")) {
                for (var binding : Binding.values()) {
                    for (var side : Direction.Type.HORIZONTAL) {
                        var id = binding.id(wood);
                        var frame = bake(id, side, sprites[0]);
                        var opening = bake(id + "_door_open", side, sprites[0]);
                        var shelf = binding.shelf(wood).getDefaultState().with(HorizontalFacingBlock.FACING, side);
                        var closed = binding.door(wood).getDefaultState().with(HorizontalFacingBlock.FACING, side);
                        var open = closed.with(BookshelfDoorBlock.OPEN, true);
                        var other = open.with(BookshelfDoorBlock.SWING_BACK, true);
                        var door = models.wrap(opening, BlockModels.getModelId(open), baker, textures);
                        var shut = models.wrap(bake(id + "_door", side, sprites[0]),
                                BlockModels.getModelId(closed), baker, textures);
                        var bookcase = models.wrap(frame, BlockModels.getModelId(shelf), baker, textures);
                        var opposite = bake(id + "_door_open", side.getOpposite(), sprites[0]);
                        var reversed = models.wrap(opposite, BlockModels.getModelId(other), baker, textures);
                        assertSame(reversed, models.wrap(opposite, BlockModels.getModelId(
                                open.with(HorizontalFacingBlock.FACING, side.getOpposite())), baker, textures));
                        assertNotSame(door, reversed);
                        assertNotSame(bookcase, shut);
                        for (var state : List.of(open, other, closed, shelf)) {
                            var pos = BlockPos.ORIGIN;
                            var mesh = BookshelfDoorPreviewTest.render(Map.of(pos, state), pos,
                                    state == open ? door : state == other ? reversed : state == closed ? shut : bookcase);
                            var seen = new HashSet<Integer>();
                            mesh.forEach(q -> seen.add(binding.slot(q)));
                            assertTrue(seen.contains(BOOKS + binding.offset));
                            assertTrue(seen.contains(List.of("walnut", "oak", "ebony").indexOf(wood)));
                            assertEquals(state != shelf, seen.contains(BRASS));
                        }
                    }
                }
            }
            assertEquals(3 * 36, tiles.size());
            // Two bindings in four directions, plus three cabinets and two pull rotations.
            assertEquals(2 * 4 * (12 + 26) + 3 + 2, baked.size());
        });
    }
}
