package com.oliver.oikos.client;

import com.oliver.oikos.LightFixture;
import com.oliver.oikos.Oikos;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.oliver.oikos.SpiralStairBlock.CAP;
import static com.oliver.oikos.SpiralStairBlock.FACING;
import static com.oliver.oikos.client.PictureLightingTest.shadowMax;
import static com.oliver.oikos.client.PictureLightingTest.shadowMin;
import static org.junit.jupiter.api.Assertions.*;

class SpiralShadowsTest {
    @BeforeAll
    static void prepare() {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        if (!Registries.ITEM_GROUP.containsId(Identifier.of("oikos", "furniture"))) new Oikos().onInitialize();
    }

    @Test
    void allWoodsShareTheSameCompactFlightsAndSolidLandings() {
        var stair = Oikos.SPIRALS.values().iterator().next();
        for (var state : stair.getStateManager().getStates()) {
            var boxes = SpiralShadows.boxes(state);
            assertTrue(boxes.size() <= 66, "Use the original plates before voxel subdivision");
            for (var other : Oikos.SPIRALS.values()) {
                assertSame(boxes, SpiralShadows.boxes(other.getDefaultState()
                        .with(FACING, state.get(FACING)).with(CAP, state.get(CAP))));
            }
        }
    }

    @Test
    void packedShadowsLeaveAirAboveEveryTreadAndUnderTheLanding() {
        var stair = Oikos.SPIRALS.values().iterator().next();
        var scene = new RailingSectionsTest.Scene();
        var beam = new Box(-2, -1, -2, 3, 2, 3);
        for (var state : stair.getStateManager().getStates()) {
            scene.cells.put(BlockPos.ORIGIN, state);
            var boxes = packed(scene, beam);
            var facing = state.get(FACING);
            // A vertical ray from above must see each quarter step in turn.
            assertEquals(.25, firstHit(boxes, facing, .5, 1.75));
            assertEquals(.50, firstHit(boxes, facing, .05, 1.75));
            assertEquals(.75, firstHit(boxes, facing, -.5, 1.40));
            assertEquals(1, firstHit(boxes, facing, -.70, 1.10));
            assertEquals(1, firstHit(boxes, facing, .5, .5));
            var above = rotate(facing, 0, 1.5, -.5);
            var below = rotate(facing, 0, -.5, -.5);
            assertEquals(state.get(CAP), hits(boxes, above, below));
            // The short collision plate alone would fail this side-on ray.
            for (double y : new double[]{.70, .85}) {
                var from = rotate(facing, -1.5, y, -.5);
                var to = rotate(facing, 1.5, y, -.5);
                assertEquals(state.get(CAP) && y > .75, hits(boxes, from, to));
            }
        }
    }

    @Test
    void aTreadCanReachIntoLightFromOutsideTheBeam() {
        var scene = new RailingSectionsTest.Scene();
        var stair = Oikos.SPIRALS.values().iterator().next();
        scene.cells.put(BlockPos.ORIGIN, stair.getDefaultState().with(FACING, Direction.WEST));
        var boxes = packed(scene, new Box(.35, -.1, 1.5, .65, 1, 1.9));
        assertEquals(.25, firstHit(boxes, Direction.WEST, .5, 1.75));
    }

    private static Vec3d rotate(Direction facing, double x, double y, double z) {
        var p = new Vec3d(x, y, z);
        for (var side = Direction.WEST; side != facing; side = side.rotateYClockwise()) {
            p = new Vec3d(1 - p.z, y, p.x);
        }
        return p;
    }

    private static double firstHit(List<Box> boxes, Direction facing, double x, double z) {
        var from = rotate(facing, x, 1.5, z);
        var to = rotate(facing, x, -.5, z);
        return boxes.stream().flatMap(b -> b.raycast(from, to).stream())
                .mapToDouble(point -> point.y).max().orElseThrow();
    }

    private static boolean hits(List<Box> boxes, Vec3d from, Vec3d to) {
        return boxes.stream().anyMatch(b -> b.raycast(from, to).isPresent());
    }

    // Read back the inline group and every overflow group used by the shader.
    private static List<Box> packed(RailingSectionsTest.Scene scene, Box beam) {
        var shadows = PictureLighting.shadows(scene, Vec3d.ZERO, Direction.NORTH,
                LightFixture.GEORGIAN_TABLE, beam, .5);
        var boxes = new ArrayList<Box>();
        for (int group = -1; group < shadows.extra().length / 12; group++) {
            for (int i = 0; i < 4; i++) {
                int lane = 12 * group + i;
                float x = group < 0 ? shadows.data().get(1, i) : shadows.extra()[lane];
                if (x == 0) continue;
                float y = group < 0 ? shadows.data().get(2, i) : shadows.extra()[lane + 4];
                float z = group < 0 ? shadows.data().get(3, i) : shadows.extra()[lane + 8];
                boxes.add(new Box(shadowMin(x), shadowMin(y), shadowMin(z),
                        shadowMax(x), shadowMax(y), shadowMax(z)));
            }
        }
        return boxes;
    }
}
