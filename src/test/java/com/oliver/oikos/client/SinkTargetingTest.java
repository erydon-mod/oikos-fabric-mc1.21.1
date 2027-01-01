package com.oliver.oikos.client;

import com.oliver.oikos.BathroomBlock;
import com.oliver.oikos.Oikos;
import com.oliver.oikos.SinkProjection;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockCollisionSpliterator;
import net.minecraft.world.CollisionView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;

import static com.oliver.oikos.BathroomBlock.*;
import static org.junit.jupiter.api.Assertions.*;

class SinkTargetingTest {
    private static final BlockPos OWNER = new BlockPos(16, 63, -17);

    @BeforeAll static void register() {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        if (Oikos.BATHROOMS.isEmpty()) new Oikos().onInitialize();
    }

    @AfterEach void reset() { RailingSections.use(null); }

    private static BlockHitResult miss(Vec3d end) {
        return BlockHitResult.createMissed(end, Direction.SOUTH, BlockPos.ofFloored(end));
    }

    @Test void eitherEndOfTheBasinTargetsItsSingleOwnerAcrossAllStylesAndFacings() {
        var world = new RailingSectionsTest.Scene();
        for (var block : Oikos.BATHROOMS) {
            if (block.fixture() != Fixture.SINK) continue;
            for (var state : block.getStateManager().getStates()) {
                if (!SinkProjection.sideways(state)) continue;
                world.cells.put(OWNER, state);
                var front = state.get(FACING);
                int shift = offsetUnits(state);
                for (int side : new int[]{-1, 1}) {
                    int lateral = shift + side * (state.get(LARGE) ? 40 : 20);
                    if (Math.abs(lateral) <= 32) continue;
                    Vec3d p = Vec3d.ofCenter(OWNER).add(0, state.get(PEDESTAL) ? .4 : -.4, 0)
                            .offset(front.rotateYCounterclockwise(), lateral / 64.0);
                    var hit = DoorTargeting.pick(world, p.offset(front, 2), miss(p.offset(front, -2)), null);
                    assertEquals(HitResult.Type.BLOCK, hit.getType(), state::toString);
                    assertEquals(OWNER, hit.getBlockPos());
                    assertNotEquals(OWNER, BlockPos.ofFloored(hit.getPos()));
                    var packet = DoorTargeting.interactionHit(world, hit);
                    assertEquals(OWNER, packet.getBlockPos());
                    assertEquals(hit.getSide(), packet.getSide());
                    assertTrue(packet.getPos().squaredDistanceTo(Vec3d.ofCenter(OWNER)) <= .75);
                    assertSame(packet, DoorTargeting.interactionHit(world, packet));
                }
            }
        }
    }

    @Test void projectingRimCanShareASlabButNeverWinsOverANearerSurfaceOrAnExactTie() {
        var world = new RailingSectionsTest.Scene();
        var sink = sink().with(LARGE, true);
        world.cells.put(OWNER, sink);
        var cell = OWNER.west();
        var eye = Vec3d.of(OWNER).add(-.125, .9, -1);
        var end = eye.add(0, 0, 4);
        world.cells.put(cell, Blocks.OAK_SLAB.getDefaultState());
        var rim = DoorTargeting.pick(world, eye, miss(end), null);
        assertEquals(OWNER, rim.getBlockPos());
        assertSame(Blocks.OAK_SLAB, world.getBlockState(cell).getBlock());
        var tie = new BlockHitResult(rim.getPos(), rim.getSide(), cell, false);
        assertSame(tie, DoorTargeting.pick(world, eye, tie, null));
        var wall = Blocks.STONE.getDefaultState();
        world.cells.put(cell, wall);
        var face = wall.getOutlineShape(world, cell).raycast(eye, end, cell);
        assertNotNull(face);
        assertSame(face, DoorTargeting.pick(world, eye, face, null));
        // An owner raycast that found the rim first must still respect the obstruction.
        assertEquals(cell, DoorTargeting.pick(world, eye, rim, null).getBlockPos());
    }

    @Test void shiftedTapsAreSelectableAndSolidAboveTheNeighbourAcrossSectionBoundaries() {
        var world = new RailingSectionsTest.Scene();
        var sink = sink().with(OFFSET, BathroomBlock.Offset.RIGHT);
        assertTrue(SinkProjection.diagonal(sink));
        assertFalse(SinkProjection.diagonal(sink.with(PEDESTAL, false)));
        world.cells.put(OWNER, sink);
        RailingSections.mark(world, OWNER);
        var eye = Vec3d.of(OWNER).add(-.1, 1.05, -1);
        var miss = miss(eye.add(0, 0, 4));
        var tap = DoorTargeting.pick(world, eye, miss, null);
        assertEquals(OWNER, tap.getBlockPos());
        assertEquals(OWNER.west().up(), BlockPos.ofFloored(tap.getPos()));
        var packet = DoorTargeting.interactionHit(world, tap);
        assertEquals(OWNER.getY() + 1, packet.getPos().y);
        assertEquals(OWNER.getX(), packet.getPos().x);

        var view = (CollisionView) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{CollisionView.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getChunkAsView" -> proxy;
                    case "getBlockState" -> world.getBlockState((BlockPos) args[0]);
                    default -> throw new AssertionError(method);
                });
        var feet = new Box(-.20, 1.04, .78, -.02, 1.2, .9).offset(OWNER);
        var hits = new BlockCollisionSpliterator<>(view, null, feet, false, (p, shape) -> p.toImmutable());
        assertTrue(hits.hasNext());
        assertEquals(OWNER, hits.next());
        assertFalse(hits.hasNext());

        world.cells.remove(OWNER);
        assertSame(miss, DoorTargeting.pick(world, eye, miss, null));
    }

    private static BlockState sink() {
        return Oikos.BATHROOMS.stream().filter(b -> b.fixture() == Fixture.SINK)
                .findFirst().orElseThrow().getDefaultState().with(FACING, Direction.NORTH);
    }
}
