package com.oliver.oikos.client;

import com.oliver.oikos.TableBlock;
import net.fabricmc.fabric.api.renderer.v1.mesh.Mesh;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.texture.Sprite;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Both rendering paths use the same neighbour selection and atlas projection. */
final class TableModel extends ForwardingBakedModel {
    private final FurnitureMeshes library;
    private final Sprite[] timber, veneer;
    private final Mesh[][] parts = new Mesh[16][];
    private final Mesh[] tops = new Mesh[256];
    private final Mesh[] returns, legs;
    private final List<BakedQuad> inventory;

    TableModel(BakedModel fallback, FurnitureMeshes library, Sprite[] timber, Sprite[] veneer,
               String style, boolean low, boolean item) {
        wrapped = fallback;
        this.library = library;
        this.timber = timber;
        this.veneer = veneer;
        String prefix = low ? "coffee/" : "";
        boolean modern = style.equals("modern");
        for (int mask = 0; mask < (item ? 1 : parts.length); mask++) {
            parts[mask] = Synapheia.tableParts(library, prefix, style, mask);
            // Only 47 combinations can occur. Each inside corner must
            // have both of its adjacent edges connected.
            int possible = TableBlock.possibleCorners(mask);
            for (int corners = 0; corners < 16; corners++) {
                if ((corners & possible) != corners) continue;
                int id = mask | (corners << 4);
                tops[id] = library.group(prefix + "top/" + (modern ? 15 : id))[Direction.NORTH.getHorizontal()];
            }
        }
        legs = library.group(prefix + style + "/leg");
        returns = library.group(prefix + style + "/return");
        inventory = item ? List.copyOf(bake(null, null)) : null;
    }

    @Override
    public boolean isVanillaAdapter() {
        return inventory != null;
    }

    @Override
    public void emitItemQuads(ItemStack stack, Supplier<Random> random, RenderContext context) {
        emit(null, null, null, 0, context.getEmitter(), null);
    }

    @Override
    public void emitBlockQuads(BlockRenderView world, BlockState state, BlockPos pos,
                               Supplier<Random> random, RenderContext context) {
        emit(world, state, pos, TableBlock.connections(world, pos, state), context.getEmitter(), null);
    }

    @Override
    public List<BakedQuad> getQuads(BlockState state, Direction side, Random random) {
        if (side != null) return List.of();
        return inventory != null ? inventory : bake(state, SodiumTerrain.current());
    }

    private List<BakedQuad> bake(BlockState state, SodiumTerrain terrain) {
        BlockPos pos = terrain == null ? null : terrain.pos;
        BlockRenderView world = terrain == null ? null : terrain.world;
        int mask = TableBlock.connections(world, pos, state);
        var result = new SodiumTerrain.Quads(terrain, mask == 15 ? 2 : mask == 0 ? 896 : 256);
        emit(world, state, pos, mask, result.editor(library.renderer), result);
        return result;
    }

    private void emit(BlockRenderView world, BlockState state, BlockPos pos, int mask,
                      QuadEmitter out, SodiumTerrain.Quads result) {
        Consumer<Mesh> draw = mesh -> mesh.forEach(q -> {
            int tile = pos == null ? 0 : Synapheia.repeatTileIndex(pos.getX(), pos.getY(), pos.getZ(), q.lightFace());
            Sprite texture = (q.tag() == FurnitureMeshes.INLAY ? veneer : timber)[tile];
            out.copyFrom(q);
            out.spriteBake(texture, 0);
            if (result == null) out.emit();
            else result.add(out, texture);
        });
        int top = TableBlock.layout(world, state, pos, mask);
        draw.accept(tops[top]);
        for (Mesh mesh : parts[mask]) draw.accept(mesh);
        // The cell inside the elbow carries both the inlay turn and the
        // two mitred rail ends on a single shared post. Straight seams need no extra faces.
        for (int corners = top >>> 4; corners != 0; corners &= corners - 1) {
            int rotation = Integer.numberOfTrailingZeros(corners);
            draw.accept(returns[rotation]);
            draw.accept(legs[rotation]);
        }
    }
}
