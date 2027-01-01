package com.oliver.oikos;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.StairShape;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.BlockItem;
import net.minecraft.state.property.Property;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.EmptyBlockView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.oliver.oikos.WoodLayerBlock.*;
import static net.minecraft.block.StairsBlock.HALF;
import static net.minecraft.block.StairsBlock.SHAPE;
import static net.minecraft.util.math.Direction.*;
import static org.junit.jupiter.api.Assertions.*;

class PolishedWoodTest {
    private static final EmptyBlockView WORLD = EmptyBlockView.INSTANCE;
    private static final BlockPos POS = BlockPos.ORIGIN;

    @BeforeAll
    static void register() {
        BookshelfBlockTest.registerFurniture();
    }

    @Test
    void polishedSetsHaveIdenticalItemsAndOnlyEditableProperties() {
        assertEquals(21, Oikos.POLISHED.size());
        for (var entry : Oikos.POLISHED.entrySet()) {
            var block = entry.getValue();
            assertSame(block, assertInstanceOf(BlockItem.class, block.asItem()).getBlock());
            var controls = switch (entry.getKey().split("_polished_")[1]) {
                case "block" -> List.of();
                case "layer" -> List.of("layers", "top");
                case "layer_vertical", "slice_vertical" -> List.of("facing", "layers");
                case "stairs" -> List.of("facing", "half");
                case "stairs_shallow_bottom", "stairs_shallow_top" -> List.of("facing");
                default -> throw new AssertionError(entry.getKey());
            };
            for (var state : block.getStateManager().getStates()) {
                assertEquals(controls, DebugStickProperties.visible(state.getProperties(), state, WORLD, POS)
                        .stream().map(Property::getName).toList());
            }
        }
    }

    @Test
    void veneersStackOnlyOnTheClickedPieceAndDisplaceWaterWhenFull() {
        for (var block : Oikos.POLISHED.values()) {
            if (!(block instanceof WoodLayerBlock board)) continue;
            var stack = board.asItem().getDefaultStack();
            var state = board.placement(UP, NORTH, Vec3d.ZERO, Blocks.AIR.getDefaultState(), true);
            var growth = board.kind() == Kind.HORIZONTAL ? UP : SOUTH;
            for (int i = 1; i <= 8; i++) {
                assertEquals(i, state.get(LAYERS));
                assertEquals(i < 8, state.get(WATERLOGGED));
                assertEquals(i < 8, board.getFluidState(state).isOf(Fluids.WATER));
                var shape = state.getOutlineShape(WORLD, POS);
                assertEquals(i / 8d, shape.getMax(growth.getAxis()));
                assertEquals(board.kind() == Kind.SLICE ? i / 8d : 1, shape.getMax(Axis.X));
                var next = board.grow(state, growth, stack, true, false);
                if (i == 8) assertNull(next);
                for (var side : Direction.values()) {
                    boolean grows = side == growth || board.kind() == Kind.HORIZONTAL && side == DOWN
                            || board.kind() == Kind.SLICE && side == EAST;
                    assertSame(grows ? next : null, board.grow(state, side, stack, true, false));
                    assertNull(board.grow(state, side, stack, true, true));
                    assertNull(board.grow(state, side, stack, false, false));
                    assertNull(board.grow(state, side, stack, false, true));
                }
                state = next;
            }
        }
    }

    @Test
    void ceilingBoardsAndCornerPostsUseTheHitAndRepeatTheirAnchorVertically() {
        var horizontal = (WoodLayerBlock) Oikos.POLISHED.get("oak_polished_layer");
        var slice = (WoodLayerBlock) Oikos.POLISHED.get("oak_polished_slice_vertical");
        var stone = Blocks.STONE.getDefaultState();
        assertTrue(horizontal.placement(DOWN, NORTH, Vec3d.ZERO, stone, false).get(TOP));
        assertTrue(horizontal.placement(WEST, NORTH, new Vec3d(0, .9, 0), stone, false).get(TOP));
        for (var anchor : Direction.Type.HORIZONTAL) {
            var x = anchor == EAST || anchor == SOUTH ? .95 : .05;
            var z = anchor == WEST || anchor == SOUTH ? .95 : .05;
            var state = slice.placement(UP, NORTH, new Vec3d(x, 0, z), stone, false);
            assertEquals(anchor, state.get(FACING));
            assertTrue(state.getOutlineShape(WORLD, POS).getBoundingBox().contains(x, .5, z));
            assertEquals(anchor.rotateYClockwise(), state.rotate(BlockRotation.CLOCKWISE_90).get(FACING));
            var reflected = state.mirror(BlockMirror.FRONT_BACK);
            assertTrue(reflected.getOutlineShape(WORLD, POS).getBoundingBox().contains(1 - x, .5, z));
            for (var side : Direction.Type.VERTICAL) {
                assertNull(slice.grow(state, side, slice.asItem().getDefaultStack(), true, false));
                assertSame(state, slice.placement(side, SOUTH, Vec3d.ZERO, state.with(LAYERS, 3), false));
            }
        }
    }

    @Test
    void upperAndLowerStairsHaveMatchingSlopesAndTwoQuarterHeightTreads() {
        for (var block : Oikos.POLISHED.values()) {
            if (!(block instanceof ShallowStairsBlock stairs)) continue;
            var state = stairs.getDefaultState().with(FACING, NORTH);
            assertEquals(stairs.upper() ? BlockHalf.TOP : BlockHalf.BOTTOM, state.get(HALF));
            double base = stairs.upper() ? .5 : 0;
            var shape = state.getOutlineShape(WORLD, POS);
            assertEquals(base - .5, shape.getMin(Axis.Y));
            assertEquals(base + .25, shape.raycast(new Vec3d(.5, 2, .75), new Vec3d(.5, -1, .75), POS).getPos().y);
            assertEquals(base + .5, shape.raycast(new Vec3d(.5, 2, .25), new Vec3d(.5, -1, .25), POS).getPos().y);
            for (var variant : stairs.getStateManager().getStates()) {
                var outline = variant.getOutlineShape(WORLD, POS);
                assertSame(outline, variant.cycle(HALF).cycle(WATERLOGGED).getOutlineShape(WORLD, POS));
                assertEquals(outline.getBoundingBox(), variant.getCollisionShape(WORLD, POS).getBoundingBox());
            }
            assertEquals(StairShape.OUTER_RIGHT, state.with(SHAPE, StairShape.OUTER_LEFT)
                    .mirror(BlockMirror.FRONT_BACK).get(SHAPE));
        }
    }
}
