package com.oliver.oikos;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockCollisionSpliterator;
import net.minecraft.world.CollisionView;
import net.minecraft.world.EmptyBlockView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.oliver.oikos.SpiralStairBlock.*;
import static org.junit.jupiter.api.Assertions.*;

class SpiralStairBlockTest {
    private static final BlockPos P = new BlockPos(16, 64, -17);

    @BeforeAll static void init() {
        BookshelfBlockTest.registerFurniture();
        Oikos.SPIRALS.values().forEach(b -> b.getStateManager().getStates().forEach(BlockState::initShapeCache));
    }

    @Test void placingFromEitherEndFollowsTheQuarterTurnAndOnlyTheHighestPivotKeepsItsLanding() {
        var air = Blocks.AIR.getDefaultState();
        assertEquals(3, Oikos.SPIRALS.size());
        for (var stair : Oikos.SPIRALS.values()) for (var facing : Direction.Type.HORIZONTAL) {
            var first = stair.placement(air, air, facing);
            assertEquals(facing, first.get(FACING));
            assertTrue(first.get(CAP));
            for (var next : Oikos.SPIRALS.values()) {
                var above = next.placement(first, air, facing);
                var below = next.placement(air, first, facing);
                assertEquals(facing.rotateYClockwise(), above.get(FACING));
                assertEquals(facing.rotateYCounterclockwise(), below.get(FACING));
                assertFalse(below.get(CAP));
                var revised = stair.getStateForNeighborUpdate(first, Direction.UP, above, null, P, P.up());
                assertFalse(revised.get(CAP));
                assertSame(first, stair.getStateForNeighborUpdate(revised, Direction.UP, air, null, P, P.up()));
                assertSame(revised, stair.placement(below, above, facing.getOpposite()));
            }
        }
    }

    @Test void eightSharedShapesKeepEveryTreadAndTheFullTurnOfWalkingClearance() {
        var stair = Oikos.SPIRALS.values().iterator().next();
        var view = EmptyBlockView.INSTANCE;
        for (var state : stair.getStateManager().getStates()) {
            var shape = state.getCollisionShape(view, P);
            var outline = state.getOutlineShape(view, P);
            assertSame(outline, state.getRaycastShape(view, P));
            assertSame(shape, state.getCullingShape(view, P));
            assertEquals(1, shape.getMax(Direction.Axis.Y));
            assertTrue(state.exceedsCube());
            assertEquals(List.of(), DebugStickProperties.visible(stair.getStateManager().getProperties(), state, view, P));
            for (var other : Oikos.SPIRALS.values()) {
                var match = other.getDefaultState().with(FACING, state.get(FACING)).with(CAP, state.get(CAP));
                assertSame(shape, match.getCollisionShape(view, P));
                assertSame(outline, match.getOutlineShape(view, P));
            }
            for (var mirror : BlockMirror.values()) assertSame(state, state.mirror(mirror).mirror(mirror));
            for (var turn : BlockRotation.values()) assertEquals(turn.rotate(state.get(FACING)), state.rotate(turn).get(FACING));
            if (state.get(CAP)) continue;
            for (var box : shape.getBoundingBoxes()) assertEquals(0, box.maxY * 4 % 1, 1e-7);
            for (double radius : new double[]{.75, .85, 1, 1.15}) {
                // A player's 0.6 x 1.8 box on a full revolution, crossing
                // section and diagonal boundaries. A second turn is overhead.
                var boxes = new java.util.ArrayList<Box>();
                var layer = state;
                for (int y = 0; y < 8; y++) {
                    for (var box : layer.getCollisionShape(view, P).getBoundingBoxes()) boxes.add(box.offset(0, y, 0));
                    layer = layer.rotate(BlockRotation.CLOCKWISE_90);
                }
                double start = (state.get(FACING).getHorizontal()) * Math.PI / 2;
                double height = .25;
                for (int step = 1; step <= 120; step++) {
                    double angle = start + Math.PI * step / 60;
                    double x = .5 + radius * Math.cos(angle), z = .5 + radius * Math.sin(angle);
                    double floor = -1, overhead = Double.POSITIVE_INFINITY;
                    for (var box : boxes) {
                        if (box.minX >= x+.3 || box.maxX <= x-.3 || box.minZ >= z+.3 || box.maxZ <= z-.3) continue;
                        if (box.maxY <= height+.6) floor = Math.max(floor, box.maxY);
                        else overhead = Math.min(overhead, box.minY);
                    }
                    // The player's front corners can reach a higher tread
                    // briefly. Never leave a gap of more than a tread below.
                    assertTrue(floor >= height - .25 && floor <= height + .5, "Uninterrupted support at " + angle);
                    assertTrue(overhead >= floor + 1.8, "Headroom in the stairwell");
                    height = floor;
                }
                assertTrue(height >= 4.25 && height < 5);
            }
        }
    }

    private CollisionView world(Map<BlockPos,BlockState> blocks) {
        return (CollisionView) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{CollisionView.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getChunkAsView" -> proxy;
                    case "getBlockState" -> blocks.getOrDefault(args[0], Blocks.AIR.getDefaultState());
                    default -> throw new AssertionError(method);
                });
    }

    @Test void pastedStairKeepsTheBaseDirectionAndCapsBothRunsAfterACut() {
        var column = new SynapheiaColumns(-64,384);
        var blocks = new HashMap<BlockPos,BlockState>();
        var stairs = List.copyOf(Oikos.SPIRALS.values());
        for (int i=0; i<19; i++) {
            blocks.put(P.up(i),stairs.get(i%3).getDefaultState().with(FACING,Direction.EAST));
            column.mark(P.getX()&15, P.getY()+64+i, P.getZ()&15);
        }
        column.apply(world(blocks),new ChunkPos(P),blocks::put);
        var facing = Direction.EAST;
        for (int i=0; i<19; i++) {
            var state = blocks.get(P.up(i));
            assertSame(stairs.get(i%3),state.getBlock());
            assertEquals(facing,state.get(FACING));
            assertEquals(i==18,state.get(CAP));
            facing = facing.rotateYClockwise();
        }
        blocks.remove(P.up(16));
        var cut = new SynapheiaColumns(-64,384);
        cut.mark(P.getX()&15,P.getY()+64+16,P.getZ()&15);
        cut.apply(world(blocks),new ChunkPos(P),blocks::put);
        assertTrue(blocks.get(P.up(15)).get(CAP));
        assertFalse(blocks.get(P.up(17)).get(CAP));
        assertTrue(blocks.get(P.up(18)).get(CAP));
    }

    @Test void vanillaCollisionIteratorFindsADiagonalTreadAcrossTwoChunkBoundaries() {
        var stair = Oikos.SPIRALS.values().iterator().next().getDefaultState().with(FACING, Direction.WEST).with(CAP, false);
        var world = world(Map.of(P,stair));
        var feet = new Box(-.65, .92, 1.05, -.05, 2.8, 1.65).offset(P);
        var hits = new BlockCollisionSpliterator<>(world, null, feet, false, (p, shape) -> p.toImmutable());
        assertTrue(hits.hasNext());
        assertEquals(P, hits.next());
        assertFalse(hits.hasNext());
    }
}
