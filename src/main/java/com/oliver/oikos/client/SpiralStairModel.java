package com.oliver.oikos.client;

import net.fabricmc.fabric.api.renderer.v1.Renderer;
import net.fabricmc.fabric.api.renderer.v1.mesh.Mesh;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.texture.Sprite;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;

import java.util.List;
import java.util.function.Supplier;

/** All finishes share four flights and four independent top landings per reload. */
final class SpiralStairModel extends ForwardingBakedModel {
    static final class Library extends FurnitureMeshes {
        Library(Renderer renderer) {
            super(renderer, "/assets/oikos/spiral/meshes.bin.gz", null);
        }

        BakedModel wrap(BakedModel model, String variant, Sprite[] boards) {
            if (variant.equals("inventory")) return model;
            int start = variant.indexOf("facing=");
            if (start < 0) return model;
            int end = variant.indexOf(',', start);
            var facing = Direction.byName(variant.substring(start + 7, end < 0 ? variant.length() : end));
            if (facing == null) return model;
            return new SpiralStairModel(model, this, boards, facing.getHorizontal(), variant.contains("cap=true"));
        }
    }

    private final Library library;
    private final Sprite[] boards;
    private final Mesh[] parts;

    private SpiralStairModel(BakedModel model, Library library, Sprite[] boards, int rotation, boolean cap) {
        wrapped = model;
        this.library = library;
        this.boards = boards;
        Mesh flight = library.group("flight")[rotation];
        parts = cap ? new Mesh[]{flight, library.group("landing")[rotation]} : new Mesh[]{flight};
    }

    @Override public boolean isVanillaAdapter() { return false; }

    @Override public void emitBlockQuads(BlockRenderView world, BlockState state, BlockPos pos,
                                         Supplier<Random> random, RenderContext context) {
        emit(pos, context.getEmitter(), null);
    }

    @Override public List<BakedQuad> getQuads(BlockState state, Direction side, Random random) {
        if (side != null) return List.of();
        var terrain = SodiumTerrain.current();
        var result = new SodiumTerrain.Quads(terrain, 196);
        emit(terrain == null ? null : terrain.pos, result.editor(library.renderer), result);
        return result;
    }

    private void emit(BlockPos pos, QuadEmitter out, SodiumTerrain.Quads result) {
        for (Mesh part : parts) part.forEach(q -> {
            // A quarter turn crosses several grain tiles. Each piece was cut
            // at the seams offline and tagged with its signed cell offsets.
            int tag = q.tag();
            int tile = pos == null ? 0 : Synapheia.repeatTileIndex(pos.getX() + (byte)(tag >> 8),
                    pos.getY() + (byte)(tag >> 16), pos.getZ() + (byte)(tag >> 24), q.lightFace());
            var sprite = boards[tile];
            out.copyFrom(q).tag(0).spriteBake(sprite, 0);
            if (result == null) out.emit();
            else result.add(out, sprite);
        });
    }
}
