package com.oliver.oikos.client;

import com.oliver.oikos.BathroomBlock;
import com.oliver.oikos.Oikos;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.*;

class BathroomWaterTest {
    @BeforeAll
    static void register() {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        if (!Registries.ITEM_GROUP.containsId(Identifier.of("oikos", "furniture"))) new Oikos().onInitialize();
    }

    @Test
    void onlyRunningPrimariesEmitAndTheirLandingPointRotatesWithTheTaps() {
        BlockPos pos = new BlockPos(15, 66, -16);
        for (var block : Oikos.BATHROOMS) {
            var off = block.getDefaultState();
            assertFalse(BathroomWater.running(off));
            for (Direction front : Direction.Type.HORIZONTAL) {
                var state = off.with(BathroomBlock.ON, true).with(BathroomBlock.FACING, front);
                assertTrue(BathroomWater.running(state));
                if (state.contains(BathroomBlock.SECONDARY)) {
                    assertFalse(BathroomWater.running(state.cycle(BathroomBlock.SECONDARY)));
                }
                var source = BathroomWater.Source.at(pos, state);
                Vec3d landing = source.surface().subtract(Vec3d.ofBottomCenter(pos)).multiply(64);
                double depth = 32 - landing.dotProduct(Vec3d.of(front.getVector()));
                var spray = source.spray();
                assertEquals(spray.depth, depth);
                if (spray == BathroomSpray.SINK) {
                    var raised = BathroomWater.Source.at(pos, state.with(BathroomBlock.PEDESTAL, true));
                    var lowered = BathroomWater.Source.at(pos, state.with(BathroomBlock.PEDESTAL, false));
                    assertEquals(pos.getY() + 59 / 64d, raised.surface().y);
                    assertEquals(raised.surface().add(0, -49 / 64d, 0), lowered.surface());
                } else {
                    assertEquals(spray.pool, landing.y);
                }
                assertEquals(spray.height, spray.elevation(0));
                assertEquals(0, spray.elevation(1));
                int across = 0;
                if (block.fixture() == BathroomBlock.Fixture.SINK) {
                    var big = BathroomWater.Source.at(pos, state.with(BathroomBlock.LARGE, true));
                    assertEquals(source.surface(), big.surface());
                    for (var shift : BathroomBlock.Offset.values()) {
                        var shifted = big.state().with(BathroomBlock.OFFSET, shift);
                        var expected = source.surface().offset(front.rotateYCounterclockwise(), BathroomBlock.offsetUnits(shifted) / 64d);
                        assertEquals(expected, BathroomWater.Source.at(pos, shifted).surface());
                    }
                }
                assertEquals(across, landing.dotProduct(Vec3d.of(front.rotateYCounterclockwise().getVector())));
                if (block.fixture() == BathroomBlock.Fixture.BATH) {
                    assertEquals(pos.offset(front.getOpposite()), BlockPos.ofFloored(source.surface()));
                }
            }
        }
    }

    @Test
    void joiningCentresBathTapsAndKeepsShowerHeadsAtTheRear() {
        var cells = new HashMap<BlockPos, BlockState>();
        var view = (BlockView) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{BlockView.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getHeight")) return 384;
                    assertEquals("getBlockState", method.getName());
                    return cells.getOrDefault(args[0], Blocks.AIR.getDefaultState());
                });
        for (var block : Oikos.BATHROOMS) {
            boolean shower = block.fixture() == BathroomBlock.Fixture.SHOWER;
            if (!shower && block.fixture() != BathroomBlock.Fixture.BATH) continue;
            for (Direction front : Direction.Type.HORIZONTAL) {
                cells.clear();
                var state = block.getDefaultState().with(BathroomBlock.ON, true).with(BathroomBlock.FACING, front);
                var side = BathroomBlock.partnerSide(state);
                var left = new BlockPos(15, 66, -16);
                var right = left.offset(front.rotateYCounterclockwise());
                cells.put(right, state);
                cells.put(right.offset(side), state.cycle(BathroomBlock.SECONDARY));
                var source = BathroomWater.Source.at(right, state);
                assertTrue(source.hasOutlet(view));
                cells.put(left, state);
                cells.put(left.offset(side), state.cycle(BathroomBlock.SECONDARY));
                assertTrue(BathroomWater.Source.at(left, state).hasOutlet(view));
                assertEquals(shower, source.hasOutlet(view));
                if (!shower) {
                    var centre = BathroomWater.Source.at(left, state).resolve(view);
                    assertEquals(source.surface().offset(front.rotateYClockwise(), .5), centre.surface());
                    assertNull(source.resolve(view));
                }
                if (shower) {
                    var top = state.cycle(BathroomBlock.SECONDARY);
                    cells.put(right.up(), top.with(BathroomBlock.MIDDLE, true));
                    cells.put(right.up(2), top.with(BathroomBlock.MIDDLE, true));
                    cells.put(right.up(3), top.with(BathroomBlock.EXTENSION, true));
                    assertEquals(source.spray().height + 128, source.resolve(view).height());
                    cells.put(right.up(), top);
                    cells.remove(right.up(2));
                    cells.remove(right.up(3));
                    var behind = right.offset(front.getOpposite());
                    cells.put(behind, state);
                    cells.put(behind.up(), state.cycle(BathroomBlock.SECONDARY));
                    assertFalse(source.hasOutlet(view));
                    assertTrue(BathroomWater.Source.at(behind, state).hasOutlet(view));
                    cells.remove(behind);
                    cells.remove(behind.up());
                }
                cells.remove(left);
                cells.remove(left.offset(side));
                assertTrue(source.hasOutlet(view));
            }
        }
    }

    @Test
    void airborneDropsStayBetweenOutletAndPoolAndRipplesAreFlat() {
        try (var storage = new net.minecraft.client.util.BufferAllocator(16384)) {
        var format = VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL;
        int stride = format.getVertexSizeByte();
        for (BathroomSpray spray : BathroomSpray.values()) {
            for (float t = 0; t < 12; t += .25f) {
                int normal = 0;
                for (boolean reduced : new boolean[]{false, true}) {
                    var buffer = new BufferBuilder(storage, VertexFormat.DrawMode.QUADS, format);
                    var batch = new BathroomSpray.Batch(buffer, new MatrixStack().peek(), 0, .6F, .8F);
                    spray.emit(batch, t, reduced);
                    var built = buffer.end();
                    var vertices = built.getBuffer();
                    int count = vertices.remaining() / (4 * stride);
                    if (!reduced) normal = count;
                    else assertTrue(count < normal);
                    assertTrue(count > 0 && count <= 52);
                    boolean ripple = false;
                    for (int i = 0; i < vertices.limit(); i += 4 * stride) {
                        boolean ring = vertices.getFloat(i + 16) == .5f;
                        ripple |= ring;
                        for (int j = i; j < i + 4 * stride; j += stride) {
                            float y = vertices.getFloat(j + 4);
                            if (ring) assertEquals(.3f, y);
                            else assertTrue(y >= 0 && y <= spray.height);
                        }
                    }
                    assertTrue(ripple);
                    built.close();
                }
            }
            }
        }
    }
}
