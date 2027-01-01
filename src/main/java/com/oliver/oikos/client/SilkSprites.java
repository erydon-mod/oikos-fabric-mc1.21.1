package com.oliver.oikos.client;

import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadView;
import net.minecraft.client.texture.Sprite;

/** Retain the authored UVs, lighting and normals when redressing a shared cloth mesh. */
final class SilkSprites {
    private SilkSprites() {}

    static void remap(QuadView q, QuadEmitter out, Sprite original, Sprite sprite) {
        if (sprite == original) return;
        float du = (sprite.getMaxU() - sprite.getMinU()) / (original.getMaxU() - original.getMinU());
        float dv = (sprite.getMaxV() - sprite.getMinV()) / (original.getMaxV() - original.getMinV());
        for (int i = 0; i < 4; i++) out.uv(i,
                sprite.getMinU() + du * (q.u(i) - original.getMinU()),
                sprite.getMinV() + dv * (q.v(i) - original.getMinV()));
    }
}
