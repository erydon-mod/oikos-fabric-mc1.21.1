package com.oliver.oikos.client;

import com.oliver.oikos.BathroomBlock;
import net.fabricmc.fabric.api.renderer.v1.mesh.Mesh;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.block.BlockState;
import net.minecraft.client.color.world.BiomeColors;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.texture.Sprite;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;

import java.util.List;
import java.util.function.Supplier;

/** A fixed shell and a small optional mesh for the water or toilet lid. */
final class BathroomModel extends ForwardingBakedModel {
    private final FurnitureMeshes library;
    private final boolean bronze;
    private final Direction right;
    private final float sinkOffset;
    private final Mesh[] fittings;
    private final List<BakedQuad> inventory;
    final Mesh[][] parts;

    BathroomModel(BakedModel fallback, FurnitureMeshes library, Mesh[][] parts, BathroomBlock block, Direction front, String variant) {
        wrapped = fallback;
        this.library = library;
        this.parts = parts;
        bronze = variant.contains("bronze=true");
        boolean item = variant.equals("inventory");
        right = front.rotateYCounterclockwise();
        sinkOffset = variant.contains("offset=right") ? .5f : variant.contains("offset=left") ? -.5f : 0;
        if (block.fixture() == BathroomBlock.Fixture.BATH && variant.contains("secondary=true")) {
            var tap = library.group(block.path() + "/tap")[front.getHorizontal()];
            fittings = parts[0].length > 1
                    ? new Mesh[]{tap, library.group(block.path() + "/jet")[front.getHorizontal()]} : new Mesh[]{tap};
        } else fittings = null;
        inventory = item ? List.copyOf(bake(null, null)) : null;
    }

    @Override
    public boolean isVanillaAdapter() {
        return inventory != null;
    }

    @Override
    public void emitBlockQuads(BlockRenderView world, BlockState state, BlockPos pos,
                               Supplier<Random> random, RenderContext context) {
        emit(context.getEmitter(), null, null, world, pos, state);
    }

    @Override
    public void emitItemQuads(ItemStack stack, Supplier<Random> random, RenderContext context) {
        emit(context.getEmitter(), null, null, null, null, null);
    }

    @Override
    public List<BakedQuad> getQuads(BlockState state, Direction side, Random random) {
        if (side != null) return List.of();
        if (inventory != null) return inventory;
        var terrain = SodiumTerrain.current();
        return terrain != null && terrain.translucent ? terrain.glass : bake(state, terrain);
    }

    private int waterTint(BlockRenderView world, BlockPos pos) {
        if (world == null || pos == null || parts[0].length == 1) return 0xff3f76e4;
        return 0xff000000 | BiomeColors.getWaterColor(world, pos);
    }

    private List<BakedQuad> bake(BlockState state, SodiumTerrain terrain) {
        var world = terrain == null ? null : terrain.world;
        var pos = terrain == null ? null : terrain.pos;
        var result = new SodiumTerrain.Quads(terrain, 512);
        emit(result.editor(library.renderer), result, terrain, world, pos, state);
        return result;
    }

    private void emit(QuadEmitter out, SodiumTerrain.Quads result, SodiumTerrain terrain,
                      BlockRenderView world, BlockPos pos, BlockState state) {
        int tint = waterTint(world, pos);
        emitParts(out, result, terrain, parts[BathroomBlock.joins(world, pos, state)], sinkOffset, tint);
        if (fittings == null) return;
        var tap = BathRuns.tap(world, pos, state);
        if (tap.outlet()) emitParts(out, result, terrain, fittings,
                tap == BathroomBlock.BathTap.RIGHT_EDGE ? .5f : 0, tint);
    }

    private void emitParts(QuadEmitter out, SodiumTerrain.Quads result, SodiumTerrain terrain,
                           Mesh[] selected, float offset, int tint) {
        for (Mesh part : selected) {
            if (!bronze && offset == 0 && result == null && part == selected[0]) {
                part.outputTo(out);
                continue;
            }
            part.forEach(q -> {
                out.copyFrom(q);
                if (offset != 0) {
                    for (int i = 0; i < 4; i++) {
                        out.pos(i, q.x(i) + right.getOffsetX() * offset, q.y(i), q.z(i) + right.getOffsetZ() * offset);
                    }
                }
                // Swap only the porcelain. Both finishes keep the original glass and water UVs.
                if (bronze && q.tag() == FurnitureMeshes.PALETTE) {
                    out.tag(FurnitureMeshes.BRASS);
                    for (int i = 0; i < 4; i++) {
                        out.uv(i, library.brass.getFrameU((i == 0 || i == 3 ? 7 : 9) / 16f),
                                library.brass.getFrameV((i < 2 ? 7 : 9) / 16f));
                    }
                }
                boolean liquid = q.tag() == FurnitureMeshes.WATER || q.tag() == FurnitureMeshes.JET;
                Sprite texture = out.tag() == FurnitureMeshes.BRASS ? library.brass : library.palette;
                if (liquid) {
                    // Daedalon recognises this exact tag and the four baked
                    // normals. Never classify the surrounding glass as water.
                    int color = q.tag() == FurnitureMeshes.JET ? tint & 0x99ffffff : tint;
                    out.tag(BasinWater.TAG).color(color, color, color, color);
                    texture = library.water;
                }
                if (result == null && liquid) BasinWater.push(out::emit);
                else if (result == null) out.emit();
                else if (terrain != null && (liquid || q.tag() == FurnitureMeshes.GLASS)) terrain.glass.add(out.toBakedQuad(texture));
                else result.add(out, texture);
            });
        }
    }
}
