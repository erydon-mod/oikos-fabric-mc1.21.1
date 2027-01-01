package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

import java.util.Locale;

import static com.oliver.oikos.PanellingBlock.*;

/** Bits denote the covered boundary, not the direction the panel grows. */
final class PanelFaces {
    private PanelFaces() {}

    // Keep the original seven serialized "part" values for single walls. For
    // all other shapes the profile is resolved independently on each face.
    // Store one representative per quarter-turn orbit and reuse FACING for
    // the rotation, rather than multiplying seven profiles by 63 face masks.
    enum Layout implements StringIdentifiable {
        SINGLE(Part.SINGLE), BOTTOM(Part.BOTTOM), TOP(Part.TOP), DADO(Part.DADO),
        EXTRA(Part.EXTRA), MIDDLE(Part.MIDDLE), CROWN(Part.CROWN),
        OPPOSITE(3), CORNER(10), CHANNEL(14), SURROUND(15),
        FLOOR(32), FLOOR_WALL(34), FLOOR_OPPOSITE(35), FLOOR_CORNER(42), FLOOR_CHANNEL(46), FLOOR_SURROUND(47),
        CEILING(16), CEILING_WALL(18), CEILING_OPPOSITE(19), CEILING_CORNER(26), CEILING_CHANNEL(30), CEILING_SURROUND(31),
        BOTH(48), BOTH_WALL(50), BOTH_OPPOSITE(51), BOTH_CORNER(58), BOTH_CHANNEL(62), ENCLOSED(63);

        final Part part;
        final int[] masks = new int[4];
        private final String name = name().toLowerCase(Locale.ROOT);

        Layout(Part part) { this(2, part); }
        Layout(int mask) { this(mask, null); }
        Layout(int mask, Part part) {
            this.part = part;
            for (var face : Direction.Type.HORIZONTAL) {
                int rotated = mask & 48;
                for (var side : Direction.Type.HORIZONTAL) {
                    if ((mask & bit(side)) != 0) {
                        rotated |= bit(Direction.fromHorizontal(side.getHorizontal() + face.getHorizontal() + 2));
                    }
                }
                masks[face.getHorizontal()] = rotated;
            }
        }

        @Override public String asString() { return name; }
    }

    private static final Layout[] BY_MASK = new Layout[64];
    private static final Layout[] PROFILES = new Layout[Part.values().length];
    private static final VoxelShape[][] SOLID = new VoxelShape[64][8];
    private static final VoxelShape[][] TARGET = new VoxelShape[64][8];
    private static final VoxelShape POST = Block.createCuboidShape(6, 0, 6, 10, 16, 10);

    static {
        for (var layout : Layout.values()) {
            if (layout.part != null) PROFILES[layout.part.ordinal()] = layout;
            if (layout.part == null || layout.part == Part.SINGLE) {
                for (int mask : layout.masks) BY_MASK[mask] = layout;
            }
        }
        for (int i = 0; i < 8; i++) {
            double d = (i + 1) / 8.0;
            SOLID[1][i] = VoxelShapes.cuboid(0, 0, 0, 1, 1, d);
            SOLID[2][i] = VoxelShapes.cuboid(0, 0, 1-d, 1, 1, 1);
            SOLID[4][i] = VoxelShapes.cuboid(1-d, 0, 0, 1, 1, 1);
            SOLID[8][i] = VoxelShapes.cuboid(0, 0, 0, d, 1, 1);
            SOLID[16][i] = VoxelShapes.cuboid(0, 1-d, 0, 1, 1, 1);
            SOLID[32][i] = VoxelShapes.cuboid(0, 0, 0, 1, d, 1);
            for (int mask = 1; mask <= 63; mask++) {
                if (BY_MASK[mask] == null) throw new IllegalStateException("Missing panel layout " + mask);
                int first = Integer.lowestOneBit(mask);
                if (first != mask) SOLID[mask][i] = VoxelShapes.union(SOLID[first][i], SOLID[mask ^ first][i]);
                TARGET[mask][i] = VoxelShapes.union(SOLID[mask][i], POST);
            }
        }
    }

    static BlockState withProfile(BlockState state, Part part) {
        return state.with(LAYOUT, PROFILES[part.ordinal()]);
    }

    static BlockState withMask(BlockState state, int mask) {
        if (mask <= 0 || mask > 63) throw new IllegalArgumentException("Invalid panel mask " + mask);
        if (faceMask(state) == mask) return state;
        var layout = BY_MASK[mask];
        var growth = state.get(FACING);
        while (layout.masks[growth.getHorizontal()] != mask) growth = growth.rotateYClockwise();
        return state.with(LAYOUT, layout).with(FACING, growth);
    }

    static BlockState mirrored(BlockState state, BlockMirror mirror) {
        int mask = faceMask(state), mirrored = mask & 48;
        for (var side : Direction.Type.HORIZONTAL) {
            if ((mask & bit(side)) != 0) mirrored |= bit(mirror.apply(side));
        }
        return withMask(state.with(FACING, mirror.apply(state.get(FACING))), mirrored);
    }

    static VoxelShape shape(BlockState state, boolean target) {
        return (target ? TARGET : SOLID)[faceMask(state)][state.get(LAYERS) - 1];
    }
}
