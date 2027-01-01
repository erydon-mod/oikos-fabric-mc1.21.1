package com.oliver.oikos;

import net.minecraft.block.BlockState;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.IntProperty;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

import static com.oliver.oikos.BookshelfDoorBlock.*;
import static com.oliver.oikos.PanelDoorBlock.*;
import static net.minecraft.block.HorizontalFacingBlock.FACING;

/** Match a complete rectangle of doors to an arch on structural edits.
 * Leave the entire arch plane, including its passage, untouched. */
public final class ArchDoorFit {
    private ArchDoorFit() {}

    static boolean isArch(BlockState state) {
        return style(state) != null;
    }

    static String style(BlockState state) {
        if (state == null || !state.contains(FACING)) return null;
        if (state.getBlock() instanceof JoineryBlock frame) {
            // A thin arch can sit far behind the door's fixed hinge plane.
            return frame.form.equals("arch") && !state.contains(JoineryBlock.LAYERS) ? frame.style : null;
        }
        var manager = state.getBlock().getStateManager();
        if (manager.getProperty("arr") == null || !(manager.getProperty("width") instanceof IntProperty)) return null;
        var id = Registries.BLOCK.getId(state.getBlock());
        if (!id.getNamespace().equals("erydon")) return null;
        String path = id.getPath();
        if (path.endsWith("_arch_georgian")) return "georgian";
        if (path.endsWith("_arch_gothic")) return "gothic";
        if (path.endsWith("_arch_modern")) return "modern";
        if (path.endsWith("_arch_romanesque")) return "romanesque";
        return null;
    }

    public static boolean aligned(BlockState support, Direction front) {
        return isArch(support) && support.get(FACING).getAxis() == front.getAxis();
    }

    private static boolean sameArch(BlockState root, BlockState other) {
        if (other == null || !other.contains(FACING) || root.get(FACING) != other.get(FACING)) return false;
        if (root.getBlock() instanceof JoineryBlock) return other.isOf(root.getBlock());
        // ERYDON can mix masonry finishes within one continuous arch.
        return !(other.getBlock() instanceof JoineryBlock) && style(root).equals(style(other));
    }

    static int stoneWidth(BlockState state) {
        var width = state.getBlock().getStateManager().getProperty("width");
        return width instanceof IntProperty property ? state.get(property) : 0;
    }

    // Both timber and stone arches can mix invisible sections with air.
    // Only the passage may be empty. Keep the jambs and curved head intact.
    private static boolean passage(String style, int width, int height, int x, int row) {
        if (x <= 0 || x >= width - 1 || row == 0) return false;
        if (style.equals("romanesque")) {
            // Romanesque has no timber equivalent. Its wide crowns span up to
            // ceil(2 * width / 3) courses with a two-cell return on each side.
            return width == 3 || row >= (2 * width + 2) / 3 && x >= 2 && x < width - 2;
        }
        return JoineryLayout.forDesign(style, "arch").emptyOpening(width, height, x, row);
    }

    static void refresh(PanelAccess access, BlockPos seed) {
        refresh(access, seed, new HashSet<>());
    }

    static void refresh(PanelAccess access, BlockPos seed, Set<BlockPos> visited) {
        if (visited.contains(seed) || !access.inBounds(seed) || !access.loaded(seed)) return;
        var start = access.state(seed);
        if (!(start.getBlock() instanceof PanelDoorBlock)) return;
        var front = start.get(FACING);
        var back = front.getOpposite();
        var right = front.rotateYCounterclockwise();
        var plane = new Direction[]{right, right.getOpposite(), Direction.UP, Direction.DOWN};
        var panel = new ArrayList<Cell>();
        var positions = new HashSet<BlockPos>();
        panel.add(new Cell(seed.toImmutable(), start));
        positions.add(seed.toImmutable());
        int first = 0, last = 0, bottom = seed.getY(), top = bottom;
        boolean loaded = true, anyFitted = false;
        for (int i = 0; i < panel.size(); i++) {
            var cell = panel.get(i);
            var at = cell.pos();
            anyFitted |= fitted(cell.before());
            int col = (at.getX()-seed.getX())*right.getOffsetX() + (at.getZ()-seed.getZ())*right.getOffsetZ();
            first = Math.min(first, col);
            last = Math.max(last, col);
            bottom = Math.min(bottom, at.getY());
            top = Math.max(top, at.getY());
            for (var dir : plane) {
                var near = at.offset(dir);
                if (positions.contains(near) || !access.inBounds(near)) continue;
                if (!access.loaded(near)) {
                    loaded = false;
                    continue;
                }
                var neighbour = access.state(near);
                if (!samePanel(start, neighbour)) continue;
                positions.add(near);
                panel.add(new Cell(near, neighbour));
            }
        }
        visited.addAll(positions);
        if (!loaded) return;
        var choice = start.get(OFFSET);
        int width = last-first+1, height = top-bottom+1;
        boolean match = (choice == Mount.CENTRE || choice == Mount.ARCH)
                && width <= 6 && (long)width*height == panel.size();
        if (!match && !anyFitted) return;

        // The edited cell can face straight through the passage. Anchor the
        // match on a known corner instead, independent of placement order.
        var origin = seed.offset(back).offset(right, first).up(top - seed.getY());
        if (!access.inBounds(origin) || !access.loaded(origin)) return;
        var root = access.state(origin);
        match &= aligned(root, front);
        if (!match && !anyFitted) return;
        boolean stone = !(root.getBlock() instanceof JoineryBlock);
        String style = style(root);
        for (var cell : panel) {
            var at = cell.pos().offset(back);
            if (!access.inBounds(at) || !access.loaded(at)) return;
            if (!match) continue;
            var support = access.state(at);
            if (support.isAir()) {
                int x = (at.getX()-origin.getX())*right.getOffsetX() + (at.getZ()-origin.getZ())*right.getOffsetZ();
                match = passage(style, width, height, x, top - at.getY());
            } else {
                match = sameArch(root, support) && (!stone || stoneWidth(support) == width);
            }
            if (!match) continue;
            // A door the right size but offset by one column, or a small patch
            // inside a taller arch, is still an unfinished assembly.
            for (var side : plane) {
                if (positions.contains(cell.pos().offset(side))) continue;
                var border = at.offset(side);
                if (!access.inBounds(border)) continue;
                if (!access.loaded(border)) return;
                if (sameArch(root, access.state(border))) match = false;
            }
        }
        var fit = !match ? Fit.NONE : "georgian".equals(style) ? Fit.GEORGIAN : Fit.STANDARD;
        if (panel.stream().allMatch(cell -> cell.before().get(FITTED) == fit)) return;
        for (var cell : panel) {
            var at = cell.pos();
            var support = at.offset(back);
            if (!access.mayModify(at) || !access.mayModify(support)) return;
            var before = cell.before();
            if (before.get(OPEN)) continue;
            // An explicit arch offset can also move: the empty centre of an
            // older Georgian door was set back by 4/64 relative to its frame.
            var backing = access.state(support);
            var next = closed(before.with(FITTED, fit), backing);
            if (closed(before, backing) != next && access.occupied(next.getBoundingBox().offset(at))) return;
        }
        writePanel(access, panel, cell -> cell.before().with(FITTED, fit));
    }
}
