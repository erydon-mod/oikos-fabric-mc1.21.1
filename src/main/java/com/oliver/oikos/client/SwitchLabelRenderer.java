package com.oliver.oikos.client;

import com.oliver.oikos.PictureLightBlock;
import com.oliver.oikos.SwitchBlock;
import com.oliver.oikos.SwitchBlockEntity;
import com.oliver.oikos.SwitchLayout;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.ToIntFunction;

/** Only the inscription uses an entity draw. The cast plaque and key stay in terrain. */
final class SwitchLabelRenderer implements BlockEntityRenderer<SwitchBlockEntity> {
    private final TextRenderer font;
    private final Map<String, Inscription> names = new LinkedHashMap<>(64, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Inscription> eldest) {
            return size() > 256;
        }
    };

    SwitchLabelRenderer(BlockEntityRendererFactory.Context context) {
        font = context.getTextRenderer();
    }

    record Inscription(String first, String second, float scale) {
        // Keep words whole where possible. A very long unbroken name
        // can fill both lines without breaking a surrogate pair.
        static Inscription fit(String name, ToIntFunction<String> width) {
            int longest = width.applyAsInt(name);
            String first = name, second = "";
            if (longest > 61) {
                for (int i = 1; i < name.length()-1; i++) {
                    if (!Character.isWhitespace(name.charAt(i))) continue;
                    var a = name.substring(0, i).stripTrailing();
                    var b = name.substring(i+1).stripLeading();
                    int span = Math.max(width.applyAsInt(a), width.applyAsInt(b));
                    if (span < longest) {
                        longest = span;
                        first = a;
                        second = b;
                    }
                }
            }
            if (longest > 92 && second.isEmpty()) {
                for (int i = 1; i < name.length(); i++) {
                    if (Character.isLowSurrogate(name.charAt(i))) continue;
                    int span = Math.max(width.applyAsInt(name.substring(0, i)), width.applyAsInt(name.substring(i)));
                    if (span < longest) {
                        longest = span;
                        first = name.substring(0, i);
                        second = name.substring(i);
                    }
                }
            }
            float scale = Math.min(second.isEmpty() ? .46f : .268f, 18f / Math.max(1, longest));
            return new Inscription(first, second, scale / 64);
        }
    }

    @Override public int getRenderDistance() { return 20; }

    @Override public void render(SwitchBlockEntity plate, float tickDelta, MatrixStack matrices,
                                 VertexConsumerProvider consumers, int light, int overlay) {
        var state = plate.getCachedState();
        var world = plate.getWorld();
        if (world == null || !(state.getBlock() instanceof SwitchBlock)) return;
        var front = state.get(SwitchBlock.FACING);
        int count = state.get(SwitchBlock.COUNT);
        double seat = PictureLightBlock.inset(world, plate.getPos(), state);
        matrices.push();
        matrices.translate(.5, .5, .5);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-front.asRotation()));
        for (int key = 0; key < count; key++) {
            String name = plate.label(key);
            if (name == null) continue;
            var text = names.computeIfAbsent(name, n -> Inscription.fit(n, font::getWidth));
            matrices.push();
            matrices.translate(SwitchLayout.x(count, key)/64d, (SwitchLayout.y(count, key)+SwitchLayout.LABEL_Y)/64d,
                    -.5 - seat + (SwitchLayout.LABEL_DEPTH + .075)/64d);
            matrices.scale(text.scale, -text.scale, text.scale);
            boolean pair = !text.second.isEmpty();
            line(text.first, pair ? -9 : -4, matrices, consumers, light);
            if (pair) line(text.second, 1, matrices, consumers, light);
            matrices.pop();
        }
        matrices.pop();
    }

    private void line(String name, int y, MatrixStack matrices, VertexConsumerProvider consumers, int light) {
        font.draw(name, -font.getWidth(name)/2f, y, 0xff28180e, false, matrices.peek().getPositionMatrix(),
                consumers, TextRenderer.TextLayerType.NORMAL, 0, light);
    }
}
