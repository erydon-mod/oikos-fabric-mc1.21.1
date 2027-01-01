package com.oliver.oikos.client;

import com.oliver.oikos.SofaBlock;
import net.fabricmc.fabric.api.renderer.v1.Renderer;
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
import java.util.function.Function;
import java.util.function.Supplier;

/** One mesh bank for all woods and silks. Each seat emits only its own slice. */
final class SofaModel extends ForwardingBakedModel {
    private static final ThreadLocal<SofaNormals> NORMALS = ThreadLocal.withInitial(SofaNormals::new);

    record Key(SofaBlock sofa, BlockState state) {}

    static final class Library {
        final FurnitureMeshes shapes;
        final Sprite[][] silks;

        Library(Renderer renderer, Function<String, Sprite> textures) {
            silks = Synapheia.silks(textures);
            shapes = new FurnitureMeshes(renderer, "/assets/oikos/sofas/meshes.bin.gz",
                    null, textures.apply("cabinet/brass"));
        }
    }

    private final Library library;
    private final Sprite[] timber, fabric;
    private final Mesh[] sections;
    private final List<BakedQuad> inventory;

    SofaModel(BakedModel fallback, Library library, Sprite[] timber, Key key) {
        wrapped = fallback;
        this.library = library;
        this.timber = timber;
        boolean item = key.state() == null;
        BlockState state = item ? key.sofa().getDefaultState() : key.state();
        fabric = library.silks[state.get(SofaBlock.SILK).ordinal()];
        sections = Synapheia.sofaParts(library.shapes, key.sofa().style(),
                item ? Direction.NORTH : state.get(SofaBlock.FACING), item);
        inventory = item ? List.copyOf(bake(null, null)) : null;
    }

    @Override
    public boolean isVanillaAdapter() { return inventory != null; }

    @Override
    public void emitItemQuads(ItemStack stack, Supplier<Random> random, RenderContext context) {
        emit(null, null, null, context.getEmitter(), null, null);
    }

    @Override
    public void emitBlockQuads(BlockRenderView world, BlockState state, BlockPos pos,
                               Supplier<Random> random, RenderContext context) {
        emit(world, state, pos, context.getEmitter(), null, NORMALS.get());
    }

    @Override
    public List<BakedQuad> getQuads(BlockState state, Direction side, Random random) {
        if (side != null) return List.of();
        return inventory != null ? inventory : bake(state, SodiumTerrain.current());
    }

    private List<BakedQuad> bake(BlockState state, SodiumTerrain terrain) {
        var result = new SodiumTerrain.Quads(terrain, 1024);
        emit(terrain == null ? null : terrain.world, state, terrain == null ? null : terrain.pos,
                result.editor(library.shapes.renderer), result, null);
        return result;
    }

    private void emit(BlockRenderView world, BlockState state, BlockPos pos, QuadEmitter out,
                      SodiumTerrain.Quads result, SofaNormals normals) {
        Mesh section = sections[sections.length == 1 ? 0 : SofaBlock.section(world, pos, state).ordinal()];
        section.forEach(q -> {
            out.copyFrom(q);
            int tag = q.tag();
            int material = tag & 255;
            Sprite sprite;
            if (material < FurnitureMeshes.PALETTE) {
                int tile = pos == null ? 0 : Synapheia.repeatTileIndex(pos.getX() + (byte)(tag >> 8),
                        pos.getY() + (byte)(tag >> 16), pos.getZ() + (byte)(tag >> 24), q.lightFace());
                sprite = timber[tile];
                if (material == FurnitureMeshes.INLAY) out.color(0xff858585, 0xff858585, 0xff858585, 0xff858585);
                out.spriteBake(sprite, 0);
            } else if (material == FurnitureMeshes.BRASS) {
                sprite = library.shapes.brass;
            } else {
                sprite = fabric[material - FurnitureMeshes.BRASS - 1];
                out.spriteBake(sprite, 0);
            }
            out.tag(0);
            if (result != null) result.add(out, sprite);
            else if (normals != null && material > FurnitureMeshes.BRASS) normals.emitOrdered(out);
            else out.emit();
        });
    }
}
