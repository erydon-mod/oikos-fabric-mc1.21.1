package com.oliver.oikos.options;

import com.oliver.oikos.*;
import net.minecraft.block.BlockState;
import net.minecraft.block.HorizontalFacingBlock;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.state.property.Property;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import java.util.ArrayList;
import java.util.List;

/** Expose authored controls, never the generated section or a hidden companion cell. */
public final class OptionPolicy {
    public static BlockPos anchor(BlockView world, BlockPos pos) { return pos; }

    public static List<Property<?>> controls(BlockView world, BlockPos pos, BlockState state) {
        var b = state.getBlock();
        if (b instanceof PanellingBlock) return PanelSides.controls(state);
        if (!(b instanceof BathroomBlock || b instanceof PictureLightBlock || b instanceof ChairBlock
                || b instanceof CabinetBlock || b instanceof SofaBlock || b instanceof TableBlock
                || b instanceof BedroomFurniture || b instanceof FourPosterBedBlock || b instanceof WindowBlock
                || b instanceof BlindBlock || b instanceof RailingBlock || b instanceof JoineryBlock
                || b instanceof WineRackBlock || b instanceof WoodLayerBlock
                || b instanceof WoodStairsBlock || BookshelfDoorBlock.isDoor(state))) return List.of();
        var start = world.getBlockState(pos);
        return DebugStickProperties.visible(state.getProperties(), state, world, pos).stream()
                .filter(state::contains)
                .filter(p -> !p.getName().matches("waterlogged|part|half|middle|secondary|extension|open_back|shape|hinge|powered"))
                .filter(p -> compatible(start, state, p)).toList();
    }

    private static boolean compatible(BlockState start, BlockState state, Property<?> p) {
        if (!start.isOf(state.getBlock()) || start == state) return true;
        if (state.getBlock() instanceof BlindBlock || state.getBlock() instanceof JoineryBlock)
            return start.get(p) != state.get(p);
        if (BookshelfDoorBlock.isDoor(state))
            return (p == BookshelfDoorBlock.OPEN) == (start.get(BookshelfDoorBlock.OPEN) != state.get(BookshelfDoorBlock.OPEN));
        return true;
    }

    public static List<BlockState> choices(BlockView world, BlockPos pos, BlockState state, Property<?> p) {
        if (state.getBlock() instanceof PanellingBlock) {
            var side = PanelSides.of(p);
            if (side != null) return side.choices(world, pos, state);
            if (p != PanellingBlock.LAYERS && (p != PanellingBlock.INLAY || !state.contains(p))) return List.of();
        }
        if (p == PictureLightBlock.FACING && state.contains(PictureLightBlock.DIAGONAL)) {
            var headings = new ArrayList<BlockState>();
            var heading = state.with(PictureLightBlock.DIAGONAL, false)
                    .with(PictureLightBlock.FACING, state.getBlock().getDefaultState().get(PictureLightBlock.FACING));
            for (int i=0; i<8; i++) {
                headings.add(heading);
                heading = DebugStickProperties.turnDeskLamp(heading, false);
            }
            return headings;
        }
        if (p == HorizontalFacingBlock.FACING && (state.getBlock() instanceof SofaBlock
                || state.getBlock() instanceof BedroomFurniture || state.getBlock() instanceof WindowBlock
                || BookshelfDoorBlock.isDoor(state))) {
            var original = world.getBlockState(pos);
            if (!original.isOf(state.getBlock())) return List.of();
            var front = original.get(HorizontalFacingBlock.FACING);
            for (var side : List.of(front.rotateYClockwise(), front.rotateYCounterclockwise())) {
                var neighbour = world.getBlockState(pos.offset(side));
                if (state.getBlock() instanceof SofaBlock ? neighbour == original
                        : neighbour.isOf(original.getBlock()) && neighbour.get(HorizontalFacingBlock.FACING) == front)
                    return List.of(state, state.with(HorizontalFacingBlock.FACING, state.get(HorizontalFacingBlock.FACING).getOpposite()));
            }
        }
        if (p == ChairBlock.FACING && state.getBlock() instanceof ChairBlock && state.get(ChairBlock.TUCKED)) {
            return Options.values(state, p).stream().map(s -> s == state || ChairBlock.canTuck(world, pos, s)
                    ? s : s.with(ChairBlock.TUCKED, false)).toList();
        }
        return Options.values(state, p);
    }

    public static String label(BlockState state, Property<?> property) {
        if (state.getBlock() instanceof PanellingBlock) {
            var side = PanelSides.of(property);
            if (side != null) return side.selected(state) ? "On" : "Off";
        }
        if (state.contains(PictureLightBlock.DIAGONAL) && property == PictureLightBlock.FACING)
            return Draft.title(DebugStickProperties.deskHeading(state));
        if (state.getBlock() instanceof CabinetBlock && property == CabinetBlock.DISPLAY)
            return Text.translatable("oikos.display." + CabinetBlock.displayId(state)).getString();
        return null;
    }

    public static boolean apply(ServerPlayerEntity player, BlockPos pos, BlockState old, BlockState desired) {
        return DebugStickProperties.applyOptions(player, pos, old, desired);
    }
}
