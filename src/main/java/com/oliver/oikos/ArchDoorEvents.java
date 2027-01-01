package com.oliver.oikos;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.block.BlockState;
import net.minecraft.block.HorizontalFacingBlock;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.chunk.ChunkSection;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

import static net.minecraft.block.HorizontalFacingBlock.FACING;

/** Coalesce edits until both layers have settled. No world reads in block or chunk callbacks. */
public final class ArchDoorEvents {
    private static final Map<ServerWorld, ArchDoorEvents> WORLDS = new WeakHashMap<>();
    private final Set<ChunkPos> loads = new HashSet<>();
    private final Map<Long, Map<BlockPos, UUID>> waiting = new HashMap<>();
    private Map<BlockPos, UUID> seeds = new HashMap<>();

    static void register() {
        ServerWorldEvents.UNLOAD.register((server, world) -> WORLDS.remove(world));
        ServerChunkEvents.CHUNK_LOAD.register((world, chunk) -> queue(world).loads.add(chunk.getPos()));
        ServerChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> queue(world).unload(chunk.getPos()));
        ServerTickEvents.END_WORLD_TICK.register(world -> queue(world).flush(world));
        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, entity) -> {
            if (world instanceof ServerWorld server && relevant(state) && server.getServer().isOnThread())
                queue(server).mark(pos, state, player.getUuid());
        });
    }

    private static ArchDoorEvents queue(ServerWorld world) {
        return WORLDS.computeIfAbsent(world, ignored -> new ArchDoorEvents());
    }

    static void placed(ServerWorld world, BlockPos pos, PlayerEntity player) {
        if (!world.getServer().isOnThread()) return;
        // An infill update in the same tick must not erase the placing player.
        var seeds = queue(world).seeds;
        if (player == null) seeds.putIfAbsent(pos.toImmutable(), null);
        else seeds.put(pos.toImmutable(), player.getUuid());
    }

    // Avoid registry lookups for unrelated changes, including ordinary facing blocks.
    static boolean relevant(BlockState state) {
        return state.getBlock() instanceof PanelDoorBlock
                || state.getBlock() instanceof HorizontalFacingBlock && ArchDoorFit.isArch(state);
    }

    public static void changed(ServerWorld world, BlockPos pos, BlockState before, BlockState after) {
        if (before == after) return;
        boolean old = relevant(before), next = relevant(after);
        if (!old && !next) return;
        // Repeated open, part or fitted updates never change the footprint.
        if (before.getBlock() instanceof PanelDoorBlock && BookshelfDoorBlock.samePanel(before, after)) return;
        if (!world.getServer().isOnThread()) return;
        var queue = queue(world);
        if (old) queue.mark(pos, before, null);
        if (next && (!after.isOf(before.getBlock()) || before.get(FACING) != after.get(FACING)))
            queue.mark(pos, after, null);
    }

    void mark(BlockPos pos, BlockState state, UUID player) {
        var front = state.get(FACING);
        if (state.getBlock() instanceof PanelDoorBlock) {
            plane(pos.toImmutable(), front, player);
        } else {
            // An extra arch cell just outside a once-complete door also invalidates it.
            plane(pos.offset(front), front, player);
            plane(pos.offset(front.getOpposite()), front, player);
        }
    }

    private void plane(BlockPos pos, Direction front, UUID player) {
        seeds.putIfAbsent(pos, player);
        seeds.putIfAbsent(pos.up(), player);
        seeds.putIfAbsent(pos.down(), player);
        seeds.putIfAbsent(pos.offset(front.rotateYClockwise()), player);
        seeds.putIfAbsent(pos.offset(front.rotateYCounterclockwise()), player);
    }

    private void unload(ChunkPos pos) {
        loads.remove(pos);
        // A future load of the owner's own chunk will rediscover it.
        waiting.values().removeIf(retry -> {
            retry.keySet().removeIf(seed -> ChunkPos.toLong(seed) == pos.toLong());
            return retry.isEmpty();
        });
    }

    void scan(ChunkSection section, ChunkPos pos, int bottom) {
        if (section.isEmpty() || !section.hasAny(s -> s.getBlock() instanceof PanelDoorBlock)) return;
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            if (section.getBlockState(x, y, z).getBlock() instanceof PanelDoorBlock)
                seeds.putIfAbsent(new BlockPos(pos.getStartX() + x, bottom + y, pos.getStartZ() + z), null);
        }
    }

    Map<BlockPos, UUID> takeSeeds() {
        var batch = seeds;
        seeds = new HashMap<>();
        return batch;
    }

    private void flush(ServerWorld world) {
        if (loads.isEmpty() && seeds.isEmpty()) return;
        for (var iterator = loads.iterator(); iterator.hasNext();) {
            var pos = iterator.next();
            var chunk = world.getChunkManager().getWorldChunk(pos.x, pos.z);
            if (chunk == null) continue;
            iterator.remove();
            var retry = waiting.remove(pos.toLong());
            if (retry != null) retry.forEach(seeds::putIfAbsent);
            var sections = chunk.getSectionArray();
            for (int i = 0; i < sections.length; i++) scan(sections[i], pos, chunk.getBottomY() + i * 16);
        }
        if (seeds.isEmpty()) return;
        var batch = takeSeeds();
        var visited = new HashSet<BlockPos>();
        // Run guarded placements before anonymous neighbours of the same panel.
        for (var entry : batch.entrySet()) if (entry.getValue() != null)
            refresh(world, entry.getKey(), entry.getValue(), visited);
        for (var entry : batch.entrySet()) if (entry.getValue() == null)
            refresh(world, entry.getKey(), null, visited);
    }

    private void refresh(ServerWorld world, BlockPos pos, UUID placer, Set<BlockPos> visited) {
        if (visited.contains(pos) || !world.isInBuildLimit(pos)) return;
        var chunk = world.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null || !(chunk.getBlockState(pos).getBlock() instanceof PanelDoorBlock)) return;
        var player = placer == null ? null : world.getPlayerByUuid(placer);
        var panel = new BookshelfDoorBlock.ServerPanel(world, player, true);
        ArchDoorFit.refresh(new Access(panel, pos, placer, waiting), pos, visited);
    }

    // A ticket can exist while the chunk is still being built. Only read a ready chunk.
    private record Access(BookshelfDoorBlock.ServerPanel panel, BlockPos seed, UUID placer,
                          Map<Long, Map<BlockPos, UUID>> waiting) implements BookshelfDoorBlock.PanelAccess {
        public boolean inBounds(BlockPos pos) { return panel.inBounds(pos); }
        public boolean loaded(BlockPos pos) {
            if (panel.loaded(pos) && panel.world().getChunkManager()
                    .getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4) != null) return true;
            waiting.computeIfAbsent(ChunkPos.toLong(pos), ignored -> new HashMap<>()).putIfAbsent(seed, placer);
            return false;
        }
        public BlockState state(BlockPos pos) {
            return panel.world().getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4).getBlockState(pos);
        }
        public boolean mayModify(BlockPos pos) { return placer == null || panel.player() != null && panel.mayModify(pos); }
        public boolean occupied(Box box) { return panel.occupied(box); }
        public boolean set(BlockPos pos, BlockState state) { return panel.set(pos, state); }
    }
}
