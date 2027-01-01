package com.oliver.oikos.options;

import com.oliver.oikos.PanellingBlock;
import net.minecraft.block.BlockState;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.Property;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;

import java.util.List;

/** Six virtual controls over the existing compact layout and rotation.
 * A side denotes the covered boundary, independent of the preview camera. */
enum PanelSides {
    NORTH(Direction.NORTH), SOUTH(Direction.SOUTH), EAST(Direction.EAST), WEST(Direction.WEST),
    CEILING(Direction.UP), FLOOR(Direction.DOWN);

    private static final PanelSides[] SIDES = values();
    private final Direction side;
    final BooleanProperty property;

    PanelSides(Direction side) {
        this.side = side;
        property = BooleanProperty.of(name().toLowerCase(java.util.Locale.ROOT));
    }

    // Draft.reset takes the first legal choice for a virtual property. Enable
    // the default wall first, so even an isolated floor can reset in one pass.
    private static final List<Property<?>> PLAIN = List.of(SOUTH.property, NORTH.property, EAST.property,
            WEST.property, CEILING.property, FLOOR.property, PanellingBlock.LAYERS);
    private static final List<Property<?>> INLAID = List.of(SOUTH.property, NORTH.property, EAST.property,
            WEST.property, CEILING.property, FLOOR.property, PanellingBlock.INLAY, PanellingBlock.LAYERS);

    static List<Property<?>> controls(BlockState state) {
        return state.contains(PanellingBlock.INLAY) ? INLAID : PLAIN;
    }

    static PanelSides of(Property<?> property) {
        for (var side : SIDES) if (side.property == property) return side;
        return null;
    }

    boolean selected(BlockState state) {
        return PanellingBlock.covers(state, side);
    }

    boolean required(BlockState state) {
        return PanellingBlock.faceMask(state) == PanellingBlock.bit(side);
    }

    List<BlockState> choices(BlockView world, BlockPos pos, BlockState state) {
        if (required(state)) return List.of(state);
        int mask = PanellingBlock.faceMask(state) ^ PanellingBlock.bit(side);
        BlockState original = world.getBlockState(pos);
        // Symmetric layouts have multiple equivalent rotations. Use the saved
        // one on a round trip so reversing a toggle cancels the edit exactly.
        BlockState next = PanellingBlock.withFaces(state, mask);
        if (state.isOf(original.getBlock()) && mask == PanellingBlock.faceMask(original)) {
            next = original.with(PanellingBlock.LAYERS, state.get(PanellingBlock.LAYERS));
            if (state.contains(PanellingBlock.INLAY)) next = next.with(PanellingBlock.INLAY, state.get(PanellingBlock.INLAY));
        } else if (PanellingBlock.singleWall(next)) {
            next = PanellingBlock.join(next, world.getBlockState(pos.down()), world.getBlockState(pos.up()));
        }
        return selected(state) == selected(state.getBlock().getDefaultState())
                ? List.of(state, next) : List.of(next, state);
    }
}
