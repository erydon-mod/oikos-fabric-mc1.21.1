package com.oliver.oikos;

import net.minecraft.block.TransparentBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.PaneBlock;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Properties;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** One bounded room survey per editor opening. No chunk loads and no background discovery. */
public final class SwitchSurvey {
    public static final int RADIUS = 18;
    public static final int MAX_FOUND = 256;
    private SwitchSurvey() {}

    public record Room(BlockPos origin, int floor, List<BlockPos> blocks, Map<BlockPos,Integer> edges) {
        /** Only the shell facing the camera comes away. Interior piers and furniture stay. */
        public boolean cut(BlockPos pos, int sides) {
            return sides != 0 && pos.getY() > floor
                    && (edges.getOrDefault(pos.withY(origin.getY()+1), 0) & sides) != 0;
        }
    }

    public static final int EAST = 1, WEST = 2, SOUTH = 4, NORTH = 8;
    private static final Direction[] SIDES = {Direction.EAST, Direction.WEST, Direction.SOUTH, Direction.NORTH};

    private static boolean partition(BlockState state) {
        if (state.getBlock() instanceof WoodLayerBlock layer) return layer.kind() == WoodLayerBlock.Kind.VERTICAL;
        var id = Registries.BLOCK.getId(state.getBlock());
        if (!id.getNamespace().equals("erydon")) return false;
        var name = id.getPath();
        if (name.endsWith("_layer_vertical") || name.contains("_window_")) return true;
        if (name.endsWith("_layer_multiface")) {
            for (var side : SIDES) {
                var property = state.getBlock().getStateManager().getProperty(side.asString());
                if (property != null && Boolean.TRUE.equals(state.get(property))) return true;
            }
        }
        return false;
    }

    static boolean wall(BlockView world, BlockPos pos, BlockState state) {
        if (state.isAir() || BookshelfDoorBlock.isOpen(state)) return false;
        var block = state.getBlock();
        if (block instanceof DoorBlock) return !state.get(DoorBlock.OPEN);
        return block instanceof BookshelfBlock || block instanceof PanelDoorBlock
                || block instanceof CabinetBlock || block instanceof PanellingBlock
                || block instanceof CofferedCeilingBlock || block instanceof TransparentBlock || block instanceof PaneBlock
                || partition(state) || state.isFullCube(world, pos);
    }

    public static Room room(BlockView world, BlockPos origin) {
        return room(world, origin, false);
    }

    // Walk the room at eye level. A pier can hide a whole bay from a single
    // sight line. Stay in the horizontal plane so a gap above a thin wall
    // cannot leak into the next room. Touch each loaded column only once.
    static Room room(BlockView world, BlockPos origin, boolean devicesOnly) {
        var eye = origin.up();
        int floor = origin.getY()-1;
        for (int d = 1; d <= 4; d++) {
            var below = origin.down(d);
            var state = JoineryBlock.read(world, below);
            if (state != null && !state.getCollisionShape(world, below).isEmpty()) {
                floor = below.getY();
                break;
            }
        }
        var interior = new ArrayList<BlockPos>();
        var seen = new HashSet<BlockPos>();
        var shell = new HashMap<BlockPos,Integer>();
        interior.add(eye);
        seen.add(eye);
        for (int i = 0; i < interior.size(); i++) {
            var from = interior.get(i);
            for (int side = 0; side < SIDES.length; side++) {
                var next = from.offset(SIDES[side]);
                if (next.getSquaredDistance(eye) > RADIUS * RADIUS) continue;
                if (seen.add(next)) {
                    var state = JoineryBlock.read(world, next);
                    if (state == null) continue;
                    if (wall(world, next, state)) shell.put(next, 1 << side);
                    else interior.add(next);
                } else if (shell.containsKey(next)) {
                    shell.put(next, shell.get(next) | (1 << side));
                }
            }
        }
        var blocks = new ArrayList<BlockPos>();
        var cursor = new BlockPos.Mutable();
        int limit = Math.min(origin.getY()+8, world.getTopY()-1);
        var roofs = new HashMap<BlockPos,Integer>();
        // Vaults often have a different height above every column. Stop at
        // the local roof, retaining lanterns and suspension in the openings.
        for (var column : interior) {
            for (int y = Math.max(floor, world.getBottomY()); y <= limit; y++) {
                cursor.set(column.getX(), y, column.getZ());
                var state = JoineryBlock.read(world, cursor);
                if (state == null || y > eye.getY() && roof(world, cursor, state)) {
                    roofs.put(column, y-1);
                    break;
                }
                if (!state.isAir() && (!devicesOnly || SwitchLights.candidate(state))) blocks.add(cursor.toImmutable());
            }
        }
        for (var entry : shell.entrySet()) {
            var column = entry.getKey();
            var wall = JoineryBlock.read(world, column);
            if (wall == null) continue;
            // A gap for a hanging light must not pull the roof back into
            // the picture on every wall. Use only the adjacent bays.
            int edge = entry.getValue(), highest = eye.getY();
            for (int i = 0; i < SIDES.length; i++) if ((edge & (1 << i)) != 0) {
                var neighbour = column.offset(SIDES[i].getOpposite());
                highest = Math.max(highest, roofs.getOrDefault(neighbour, limit));
            }
            // If we reached both sides of a pier, keep it in either view.
            if ((edge & (EAST|WEST)) == (EAST|WEST)) edge &= ~(EAST|WEST);
            if ((edge & (NORTH|SOUTH)) == (NORTH|SOUTH)) edge &= ~(NORTH|SOUTH);
            entry.setValue(edge);
            int base = partition(wall) ? floor + 1 : floor;
            for (int y = Math.max(base, world.getBottomY()); y <= highest; y++) {
                cursor.set(column.getX(), y, column.getZ());
                var state = JoineryBlock.read(world, cursor);
                if (state == null || state.isAir() || devicesOnly && !SwitchLights.candidate(state)) continue;
                if (y > eye.getY() && overhead(state)) continue;
                blocks.add(cursor.toImmutable());
            }
        }
        blocks.sort(java.util.Comparator.comparingDouble(p -> p.getSquaredDistance(origin)));
        return new Room(origin, floor, List.copyOf(blocks), Map.copyOf(shell));
    }

    private static boolean roof(BlockView world, BlockPos pos, BlockState state) {
        if (state.isAir() || SwitchLights.candidate(state)) return false;
        return state.isFullCube(world, pos) || overhead(state);
    }

    private static boolean overhead(BlockState state) {
        if (state.getBlock() instanceof CofferedCeilingBlock || state.getBlock() instanceof CorniceBlock) return true;
        if (state.contains(Properties.SLAB_TYPE) && state.get(Properties.SLAB_TYPE) == SlabType.TOP) return true;
        if (LayerSupport.depth(state) != 0) {
            Boolean top = LayerSupport.top(state);
            if (top != null) return top;
        }
        var id = Registries.BLOCK.getId(state.getBlock());
        var name = id.getPath();
        if (id.getNamespace().equals("themelios")) return name.contains("_cornice_");
        if (!id.getNamespace().equals("erydon")) return false;
        if (name.contains("ceiling_coffered_") || SpotlightMount.helper(state)) return true;
        if (name.startsWith("cover_") && state.contains(Properties.FACING))
            return state.get(Properties.FACING) == Direction.UP;
        if (name.contains("_arch_")) {
            var arrangement = state.getBlock().getStateManager().getProperty("arr");
            return arrangement != null && state.get(arrangement) instanceof StringIdentifiable section
                    && section.asString().contains("top");
        }
        return name.contains("_slope_") && state.contains(Properties.BLOCK_HALF)
                && state.get(Properties.BLOCK_HALF) == BlockHalf.TOP;
    }

    public static Map<BlockPos,BlockPos> discover(World world, BlockPos origin) {
        // The server walks the same footprint but retains only device cells.
        return devices(room(world, origin, true), pos -> SwitchLights.resolve(world, pos));
    }

    static Map<BlockPos,BlockPos> devices(Room room, Function<BlockPos,SwitchLights.Fixture> resolve) {
        var result = new LinkedHashMap<BlockPos,BlockPos>();
        var panels = new HashSet<BlockPos>();
        var present = new HashSet<>(room.blocks());
        for (var pos : room.blocks()) {
            if (panels.contains(pos)) continue;
            var fixture = resolve.apply(pos);
            if (fixture == null) continue;
            panels.addAll(fixture.panel());
            var key = fixture.anchor();
            if (result.containsKey(key) || !SwitchNetwork.inReach(room.origin(), key)) continue;
            // Pin a wide blind or rack at its nearest visible section.
            var body = fixture.panel().isEmpty() ? fixture.bottom() : pos;
            if (present.contains(body) && SwitchNetwork.inReach(room.origin(), body)) result.put(key, body);
            if (result.size() >= MAX_FOUND) break;
        }
        return result;
    }
}
