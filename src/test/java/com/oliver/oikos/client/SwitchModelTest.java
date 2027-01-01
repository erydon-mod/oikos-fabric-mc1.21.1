package com.oliver.oikos.client;

import net.minecraft.util.Identifier;
import com.oliver.oikos.Oikos;
import com.oliver.oikos.PanellingBlock;
import com.oliver.oikos.SwitchBlock;
import com.oliver.oikos.SwitchLayout;
import net.fabricmc.fabric.api.renderer.v1.material.BlendMode;
import net.fabricmc.fabric.impl.client.indigo.renderer.IndigoRenderer;
import net.minecraft.client.render.block.BlockModels;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.util.ModelIdentifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.EmptyBlockView;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Map;

import static com.oliver.oikos.client.BookshelfDoorPreviewTest.render;
import static com.oliver.oikos.client.BookshelfPreviewTest.*;
import static org.junit.jupiter.api.Assertions.*;

class SwitchModelTest {
    @Test
    void nameFieldFitsShortLongAndUnbrokenNames() {
        for (var name : new String[]{"Hall", "Dining room", "Upstairs east landing",
                "ABCDEFGHIJKLMNOPQRSTUVWXYZ", "abcdefgh\ud83d\udca1ijklmnop"}) {
            var text = SwitchLabelRenderer.Inscription.fit(name, s -> s.codePointCount(0, s.length()) * 6);
            assertEquals(name.replace(" ", ""), (text.first() + text.second()).replace(" ", ""));
            assertFalse(Character.isHighSurrogate(text.first().charAt(text.first().length() - 1)));
            assertEquals(name.equals("Hall"), text.second().isEmpty());
            for (var line : new String[]{text.first(), text.second()}) {
                assertTrue(text.scale()*64 * line.codePointCount(0, line.length())*6 <= 18.001);
            }
        }
    }

    @Test
    void theSelectedKeyAloneMovesAndEachBankStaysWithinItsBackingPanel() {
        var pos = new BlockPos(0, 64, -16);
        withAtlas(atlas -> {
            var models = new OikosClient.Models(IndigoRenderer.INSTANCE);
            for (var plate : Oikos.SWITCHES) for (var front : Direction.Type.HORIZONTAL) {
                var base = bake(plate.path(), front, atlas[0]);
                var state = plate.getDefaultState().with(SwitchBlock.FACING, front).with(SwitchBlock.COUNT, 4);
                var rest = models.wrap(base, BlockModels.getModelId(state), null, key -> atlas[0]);
                var all = rest.getQuads(state, null, null);
                int perKey = all.size() / 4;
                assertEquals(rest.getQuads(state.with(SwitchBlock.COUNT, 1), null, null).size(), perKey);
                for (int key = 0; key < 4; key++) {
                    var down = state.with(SwitchBlock.KEY, key).with(SwitchBlock.PRESSED, true);
                    var clicked = models.wrap(base, BlockModels.getModelId(down), null, k -> atlas[0]);
                    var moved = clicked.getQuads(down, null, null);
                    assertEquals(all.size(), moved.size());
                    int changed = 0;
                    for (int q = 0; q < all.size(); q++) {
                        if (Arrays.equals(all.get(q).getVertexData(), moved.get(q).getVertexData())) continue;
                        assertEquals(key, q / perKey);
                        changed++;
                    }
                    assertTrue(changed > 0);
                }
                for (int n = 2; n <= SwitchLayout.MAX; n++) for (int layers : new int[]{1,2,8}) {
                    var panel = Oikos.PANELLING.get(0).getDefaultState().with(PanellingBlock.LAYERS, layers)
                            .with(PanellingBlock.FACING, front);
                    var shown = state.with(SwitchBlock.COUNT, n);
                    var map = Map.of(pos, shown, pos.offset(front.getOpposite()), panel);
                    float face = (layers - 8) / 8f;
                    int[] quads = {0};
                    render(map, pos, rest).forEach(q -> {
                        quads[0]++;
                        for (int v = 0; v < 4; v++) {
                            double depth = .5 + (q.x(v)-.5)*front.getOffsetX() + (q.z(v)-.5)*front.getOffsetZ();
                            assertTrue(depth > -1 && depth <= face + .126);
                            assertTrue(q.y(v) > 0 && q.y(v) < 1);
                        }
                    });
                    assertTrue(quads[0] > n * perKey); // support feet on carved panels
                }
            }
        });
    }

    @Test
    void switchesAndButtonsBakeToSolidMetalWithinTheSelectionOutline() {
        var pos = new BlockPos(1,73,-16);
        withAtlas(atlas -> {
            var models = new OikosClient.Models(IndigoRenderer.INSTANCE);
            for (var plate : Oikos.SWITCHES) {
                var base = bake(plate.path(), Direction.NORTH, atlas[0]);
                var icon = models.wrap(base, new ModelIdentifier(Identifier.of("oikos", plate.path()), "inventory"), null, key -> atlas[0]);
                assertTrue(icon.isVanillaAdapter());
                var quads = icon.getQuads(null, null, null);
                assertFalse(quads.isEmpty());
                for (var q : quads) for (int i = 0; i < 4; i++) for (int j = 0; j < 3; j++) {
                    float value = Float.intBitsToFloat(q.getVertexData()[i*8 + j]);
                    assertTrue(value > 0 && value < 1);
                }
                for (var front : Direction.Type.HORIZONTAL) {
                    var state = plate.getDefaultState().with(SwitchBlock.FACING, front);
                    var idle = models.wrap(base, BlockModels.getModelId(state), null, key -> atlas[0]);
                    var down = state.cycle(SwitchBlock.PRESSED);
                    var pressed = models.wrap(base, BlockModels.getModelId(down), null, key -> atlas[0]);
                    var first = idle.getQuads(state, null, null);
                    var second = pressed.getQuads(down, null, null);
                    assertEquals(first.size(), second.size());
                    assertArrayEquals(first.get(0).getVertexData(), second.get(0).getVertexData());
                    assertFalse(Arrays.equals(first.get(first.size()-1).getVertexData(),
                            second.get(second.size()-1).getVertexData()));
                    for (var model : new BakedModel[]{idle, pressed}) {
                        assertTrue(SodiumTerrain.furniture(model));
                        var box = state.getOutlineShape(EmptyBlockView.INSTANCE, pos).getBoundingBox().expand(.001);
                        render(Map.of(pos, state), pos, model).forEach(q -> {
                            assertEquals(BlendMode.SOLID, q.material().blendMode());
                            assertFalse(q.material().emissive());
                            assertEquals(1, q.faceNormal().length(), .015);
                            for (int v = 0; v < 4; v++) assertTrue(box.contains(q.x(v),q.y(v),q.z(v)));
                        });
                    }
                    var parts = PanellingBlock.Part.values();
                    for (var wall : Oikos.PANELLING) for (int i = 1; i <= 8; i++) {
                        var part = parts[(i - 1) % parts.length];
                        var panel = PanellingBlock.withPart(wall.getDefaultState(), part).with(PanellingBlock.LAYERS, i);
                        float seat = switch (wall.style()) {
                            case "modern" -> 8.2f;
                            case "georgian" -> switch (part) {
                                case DADO, EXTRA -> 4.25f;
                                default -> 4.03f;
                            };
                            default -> switch (part) {
                                case DADO, EXTRA -> plate.style().equals("gothic") ? 3.82f : 5.51f;
                                case BOTTOM, MIDDLE -> 3.31f;
                                case TOP, CROWN -> 3.68f;
                                case SINGLE -> plate.style().equals("modern") ? 3.31f : 3.68f;
                            };
                        };
                        for (var growth : new Direction[]{front, front.getOpposite()}) {
                            double inset = (front == growth ? (8 - i) / 8.0 : 0) + PanellingMeshes.woodRecess(seat, i);
                            var scene = Map.of(pos, state, pos.offset(front.getOpposite()),
                                    panel.with(PanellingBlock.FACING, growth));
                            // Every plate and toggle vertex translates by the same amount.
                            // No connector geometry may remain between the two surfaces.
                            int[] count = {0};
                            render(scene, pos, idle).forEach(q -> {
                                int[] flat = first.get(count[0]++).getVertexData();
                                for (int v = 0; v < 4; v++) {
                                    assertEquals(Float.intBitsToFloat(flat[v*8]) - front.getOffsetX()*inset, q.x(v), 1e-6);
                                    assertEquals(Float.intBitsToFloat(flat[v*8+1]), q.y(v), 1e-6);
                                    assertEquals(Float.intBitsToFloat(flat[v*8+2]) - front.getOffsetZ()*inset, q.z(v), 1e-6);
                                }
                            });
                            assertEquals(first.size(), count[0]);
                        }
                    }
                }
            }
        });
    }
}
