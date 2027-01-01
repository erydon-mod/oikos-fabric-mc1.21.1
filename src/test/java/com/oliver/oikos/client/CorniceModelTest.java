package com.oliver.oikos.client;

import com.oliver.oikos.CorniceBlock;
import com.oliver.oikos.CorniceBlock.Turn;
import com.oliver.oikos.Oikos;
import com.oliver.oikos.PanellingBlock;
import net.fabricmc.fabric.impl.client.indigo.renderer.IndigoRenderer;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.render.block.BlockModels;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockRenderView;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import static com.oliver.oikos.client.BookshelfPreviewTest.timberOffset;
import static com.oliver.oikos.CorniceBlock.FACING;
import static com.oliver.oikos.PanellingBlock.LAYERS;
import static com.oliver.oikos.client.BookshelfDoorPreviewTest.render;
import static com.oliver.oikos.client.BookshelfPreviewTest.*;
import static org.junit.jupiter.api.Assertions.*;

class CorniceModelTest {
    private static final BlockPos POS = new BlockPos(-16, 72, 15);

    private static BlockRenderView view(Map<BlockPos, BlockState> cells) {
        return (BlockRenderView) Proxy.newProxyInstance(CorniceModelTest.class.getClassLoader(),
                new Class<?>[]{BlockRenderView.class}, (proxy, method, args) -> {
                    assertEquals("getBlockState", method.getName());
                    return cells.getOrDefault(args[0], Blocks.AIR.getDefaultState());
                });
    }

    @Test
    void armsReachEachWallAndTheCornerCanBeOwnedByEitherRun() {
        withAtlas(atlas -> {
            assertEquals(9, Oikos.CORNICES.size());
            var cells = new HashMap<BlockPos, BlockState>();
            var view = view(cells);
            var panel = Oikos.PANELLING.get(0).getDefaultState();
            for (var trim : Oikos.CORNICES) for (var a : Direction.Type.HORIZONTAL) {
                assertEquals(4, trim.getStateManager().getStates().size());
                var b = a.rotateYClockwise();
                var main = trim.getDefaultState().with(FACING, a);
                var side = main.with(FACING, b);
                assertFalse(main.hasBlockEntity());
                for (int i = 1; i <= 8; i++) for (int j = 1; j <= 8; j++) {
                    cells.clear();
                    cells.put(POS.offset(a.getOpposite()), panel.with(FACING, a).with(LAYERS, i));
                    cells.put(POS.offset(b.getOpposite()), panel.with(FACING, b).with(LAYERS, j));
                    assertEquals(Turn.STRAIGHT, CorniceBlock.layout(view, POS, main).turn());
                    cells.put(POS.offset(a), side);
                    cells.put(POS.offset(b), main);
                    var fit = CorniceBlock.layout(view, POS, main);
                    assertEquals(new CorniceBlock.Layout(a, Turn.INNER, 8-i, 8-j), fit);
                    assertEquals(fit, CorniceBlock.layout(view, POS, side));
                    var box = main.getOutlineShape(view, POS).getBoundingBox();
                    assertEquals(1+(8-i)/8., a.getOffsetX() == 0 ? box.getLengthZ() : box.getLengthX());
                    assertEquals(1+(8-j)/8., b.getOffsetX() == 0 ? box.getLengthZ() : box.getLengthX());
                    assertEquals(.75, box.minY);
                    assertEquals(1, box.maxY);
                    assertFalse(main.getCollisionShape(view, POS).getBoundingBoxes().stream()
                            .anyMatch(p -> p.contains(.5, .9, .5)), "room corner was boxed in");
                }
                cells.clear();
                cells.put(POS.offset(a.getOpposite()), side);
                cells.put(POS.offset(b.getOpposite()), main);
                var outer = CorniceBlock.layout(view, POS, main);
                assertEquals(new CorniceBlock.Layout(a, Turn.OUTER, 0, 0), outer);
                assertEquals(outer, CorniceBlock.layout(view, POS, side));
                assertEquals(3/16., outer.shape().getBoundingBox().getLengthX());
                cells.clear();
                cells.put(POS.offset(a), Oikos.CORNICES.get((Oikos.CORNICES.indexOf(trim)+1)%6)
                        .getDefaultState().with(FACING, b));
                assertEquals(Turn.STRAIGHT, CorniceBlock.layout(view, POS, main).turn());
            }
        });
    }

    @Test
    void recessedEndsArePickableEvenWhenTheRayNeverEntersTheirOwner() {
        withAtlas(atlas -> {
            for (var front : Direction.Type.HORIZONTAL) {
                var state = Oikos.CORNICES.get(0).getDefaultState().with(FACING, front);
                var support = POS.offset(front.getOpposite());
                var panel = Oikos.PANELLING.get(0).getDefaultState().with(FACING, front).with(LAYERS, 1);
                var world = view(Map.of(POS, state, support, panel));
                var eye = Vec3d.ofCenter(support).offset(front, -.3).add(0, -1, 0);
                var miss = BlockHitResult.createMissed(eye.add(0, 2, 0), Direction.UP, support.up());
                var hit = DoorTargeting.pick(world, eye, miss, null);
                assertEquals(POS, hit.getBlockPos());
                assertEquals(Direction.DOWN, hit.getSide());
                var packet = DoorTargeting.interactionHit(world, hit);
                assertEquals(POS, packet.getBlockPos());
                assertTrue(packet.getPos().distanceTo(Vec3d.ofCenter(POS)) < 1);
            }
        });
    }

    @Test
    void bothRenderingPathsUseTheSameMitresAndStayOnTheWoodAtlas() {
        withAtlas(atlas -> {
            var models = new OikosClient.Models(IndigoRenderer.INSTANCE);
            var panel = Oikos.PANELLING.get(0).getDefaultState();
            for (var trim : Oikos.CORNICES) for (var a : Direction.Type.HORIZONTAL) {
                var b = a.rotateYClockwise();
                var state = trim.getDefaultState().with(FACING, a);
                var base = bake(trim.path(), a, atlas[0]);
                var model = assertInstanceOf(CorniceModel.class, models.wrap(base, BlockModels.getModelId(state),
                        null, id -> {
                            String name = id.getTextureId().getPath();
                            int i = Integer.parseInt(name.substring(name.lastIndexOf('/')+1));
                            return atlas[i+timberOffset(name.split("/")[1])];
                        }));
                assertTrue(SodiumTerrain.furniture(model));
                for (Turn turn : Turn.values()) {
                    var cells = new HashMap<BlockPos, BlockState>();
                    cells.put(POS, state);
                    cells.put(POS.up(), Oikos.COFFERS.get(0).getDefaultState());
                    if (turn != Turn.OUTER) {
                        cells.put(POS.offset(a.getOpposite()), panel.with(FACING,a));
                        cells.put(POS.offset(b.getOpposite()), panel.with(FACING,b));
                    }
                    if (turn == Turn.INNER) cells.put(POS.offset(a), state.with(FACING,b));
                    if (turn == Turn.OUTER) cells.put(POS.offset(a.getOpposite()), state.with(FACING,b));
                    var raw = render(cells, POS, model);
                    int[] count = {0};
                    raw.forEach(q -> {
                        count[0]++;
                        assertTrue(q.faceNormal().isFinite());
                        String wood = q.tag() == FurnitureMeshes.INLAY ? Oikos.inlayWood(trim.wood()) : trim.wood();
                        int slot = timberOffset(wood) + Synapheia.repeatTileIndex(POS.getX(),POS.getY(),POS.getZ(),q.lightFace());
                        for (int v = 0; v < 4; v++) {
                            assertTrue(q.y(v) >= .75 && q.y(v) <= 1, "coffer envelope");
                            float u = q.u(v)*SLOTS - slot;
                            assertTrue(u >= 0 && u <= 1 && q.v(v) >= 0 && q.v(v) <= 1, "UV escaped tile");
                        }
                    });
                    assertTrue(count[0] > 0 && count[0] <= 1024);
                    new SodiumTerrain(view(cells), POS).render(() ->
                            assertEquals(count[0], model.getQuads(state, null, null).size()));
                }
            }
        });
    }
}
