package com.oliver.oikos.client;

import com.oliver.oikos.CabinetBlock;
import com.oliver.oikos.HingeMotion;
import net.fabricmc.fabric.api.renderer.v1.mesh.Mesh;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadView;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.TexturedRenderLayers;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.RotationAxis;

/** Only moving leaves use entity buffers. Cases and displays stay in terrain. */
final class CabinetRenderer {
    private CabinetRenderer() {}

    static boolean moving(BlockPos pos, BlockState state) {
        return pos != null && state != null && DoorAnimations.movingModel(pos, state) instanceof CabinetModel;
    }

    static HingeMotion transition(BlockState before, BlockState after, HingeMotion previous, long tick) {
        if (!after.isOf(before.getBlock()) || before.get(CabinetBlock.FACING) != after.get(CabinetBlock.FACING)
                || before.get(CabinetBlock.PART) != after.get(CabinetBlock.PART)) return null;
        // Changing the display or inlay preserves an active swing but never starts one.
        boolean open = after.get(CabinetBlock.OPEN);
        return before.get(CabinetBlock.OPEN) == open ? previous : HingeMotion.begin(tick, open, previous);
    }

    static void draw(CabinetModel model, BlockPos pos, BlockState target, float progress, MatrixStack stack,
                     VertexConsumerProvider consumers, int light) {
        float angle = progress * 92;
        boolean inlay = model.inlay(target);
        leaf(model, model.left, pos, inlay, true, angle, stack, consumers, light);
        leaf(model, model.right, pos, inlay, false, angle, stack, consumers, light);
    }

    static void pose(MatrixStack matrices, Direction front, boolean left, float degrees) {
        // Native hinge axes (3.8, 2) and (60.2, 2) are shared by all three fronts.
        pose(matrices, front, left, degrees, 28.2 / 64, 30d / 64);
    }

    static void pose(MatrixStack matrices, Direction front, boolean left, float degrees,
                     double halfWidth, double offset) {
        double along = left ? halfWidth : -halfWidth;
        double x = .5 + front.getOffsetX() * offset - front.getOffsetZ() * along;
        double z = .5 + front.getOffsetZ() * offset + front.getOffsetX() * along;
        matrices.translate(x, 0, z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(left ? -degrees : degrees));
        matrices.translate(-x, 0, -z);
    }

    private static void leaf(CabinetModel model, Mesh mesh, BlockPos pos, boolean inlay, boolean left,
                             float angle, MatrixStack stack, VertexConsumerProvider consumers, int light) {
        stack.push();
        pose(stack, model.front, left, angle);
        var entry = stack.peek();
        // Solid leaves never change layer. A glazed leaf can switch back
        // from translucent, so do not retain its consumer across a switch.
        var solid = model.glazed ? null : consumers.getBuffer(TexturedRenderLayers.getEntitySolid());
        mesh.forEach(q -> {
            int kind = q.tag();
            if (kind == CabinetMeshes.INLAY && !inlay) return;
            var tile = kind < CabinetMeshes.PALETTE ? model.wood(kind, pos, q.lightFace()) : null;
            var vertices = solid != null ? solid : consumers.getBuffer(kind == CabinetMeshes.GLASS ?
                    TexturedRenderLayers.getEntityTranslucentCull() : TexturedRenderLayers.getEntitySolid());
            drawQuad(entry, vertices, q, tile, light);
        });
        stack.pop();
    }

    static void drawQuad(MatrixStack.Entry entry, VertexConsumer vertices, QuadView q, Sprite tile, int light) {
        // Moving rack panes use the cabinet palette's crystal island. Retain
        // a proper UV rectangle so shaders can derive the tangent basis.
        boolean crystal = tile != null && q.tag() == CabinetMeshes.GLASS;
        for (int i = 0; i < 4; i++) {
            float u = tile == null ? q.u(i) : tile.getFrameU((crystal ? (i == 1 || i == 2 ? 9.5f : 8.5f) : q.u(i)) / 16f);
            float v = tile == null ? q.v(i) : tile.getFrameV((crystal ? (i < 2 ? 1.5f : .5f) : q.v(i)) / 16f);
            vertices.vertex(entry.getPositionMatrix(), q.x(i), q.y(i), q.z(i))
                    .color(255, 255, 255, 255).texture(u, v).overlay(OverlayTexture.DEFAULT_UV).light(light)
                    .normal(entry, q.normalX(i), q.normalY(i), q.normalZ(i));
        }
    }
}
