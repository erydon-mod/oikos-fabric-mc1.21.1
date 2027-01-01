package com.oliver.oikos.client;

import com.oliver.oikos.BathroomBlock;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Index running fixtures on the client. No server ticker, block entities or sound packets. */
public final class BathroomWater {
    private static final int RANGE = 14, MAX_VISIBLE = 12, MAX_AUDIBLE = 4;
    private static final Long2ObjectOpenHashMap<Map<BlockPos, Source>> chunks = new Long2ObjectOpenHashMap<>();
    private static final List<Source> nearby = new ArrayList<>(MAX_VISIBLE + 1);
    private static final Map<Source, SoundInstance> voices = new HashMap<>();
    private static ClientWorld owner;

    private BathroomWater() {}

    static void register() {
        ClientChunkEvents.CHUNK_LOAD.register((world, chunk) -> {
            useWorld(world);
            chunks.remove(chunk.getPos().toLong());
            BathRuns.unload(chunk.getPos().toLong());
            // Vanilla checks the section palette before visiting any positions.
            chunk.forEachBlockMatchingPredicate(s -> running(s) || BathRuns.rear(s), (pos, state) -> changed(world, pos, state));
        });
        ClientChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> {
            if (world == owner) {
                chunks.remove(chunk.getPos().toLong());
                BathRuns.unload(chunk.getPos().toLong());
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(BathroomWater::tick);
        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            if (context.world() == owner && !nearby.isEmpty()) BathroomSpray.draw(context, nearby);
        });
    }

    private static void useWorld(ClientWorld world) {
        if (world == owner) return;
        owner = world;
        chunks.clear();
        BathRuns.clear();
        nearby.clear();
        voices.values().forEach(MinecraftClient.getInstance().getSoundManager()::stop);
        voices.clear();
    }

    static boolean running(BlockState state) {
        return state.getBlock() instanceof BathroomBlock && state.get(BathroomBlock.ON)
                && (!state.contains(BathroomBlock.SECONDARY) || !state.get(BathroomBlock.SECONDARY));
    }

    public static void changed(ClientWorld world, BlockPos pos, BlockState state) {
        if (world != owner) return;
        BathRuns.changed(pos, state);
        long key = ChunkPos.toLong(pos);
        if (running(state)) {
            var source = Source.at(pos.toImmutable(), state);
            chunks.computeIfAbsent(key, k -> new HashMap<>()).put(source.pos, source);
        } else {
            var sources = chunks.get(key);
            if (sources != null && sources.remove(pos) != null && sources.isEmpty()) chunks.remove(key);
        }
    }

    record Source(BlockPos pos, BlockState state, BathroomSpray spray, Vec3d surface, int height) {
        static Source at(BlockPos pos, BlockState state) {
            var fixture = ((BathroomBlock) state.getBlock()).fixture();
            var spray = BathroomSpray.of(fixture);
            Direction front = state.get(BathroomBlock.FACING);
            var center = Vec3d.ofBottomCenter(pos).offset(front, (32 - spray.depth) / 64.0);
            if (fixture == BathroomBlock.Fixture.SINK) {
                center = center.offset(front.rotateYCounterclockwise(), BathroomBlock.offsetUnits(state) / 64d);
            }
            int pool = spray.pool;
            if (spray == BathroomSpray.SINK && !state.get(BathroomBlock.PEDESTAL)) pool -= BathroomBlock.COUNTER_DROP;
            return new Source(pos, state, spray, center.add(0, pool / 64.0, 0), spray.height);
        }

        // A join can move the tap without changing this section's block state.
        boolean hasOutlet(BlockView world) {
            return switch (spray) {
                case BATH -> BathroomBlock.BathTap.at(world, pos, state).outlet();
                case SHOWER -> (BathroomBlock.joins(world, pos, state) & BathroomBlock.BACK) == 0;
                default -> true;
            };
        }

        // Resolve the outlet from the original tray each tick. Neither the
        // lower tray nor its valve changes when a higher panel is inserted.
        Source resolve(BlockView world) {
            if (!BathroomBlock.isPaired(state)) return this;
            var other = pos.offset(BathroomBlock.partnerSide(state));
            int fall = spray.height;
            if (spray == BathroomSpray.SHOWER) {
                if (!hasOutlet(world)) return null;
                // New panels and old free extensions can occur in one column.
                // Their drop and back-wall flags are independent of the valve.
                for (int i = 0; i < world.getHeight(); i++) {
                    var layer = world.getBlockState(other);
                    if (!layer.isOf(state.getBlock()) || !layer.get(BathroomBlock.SECONDARY)
                            || layer.get(BathroomBlock.FACING) != state.get(BathroomBlock.FACING)
                            || layer.get(BathroomBlock.ON) != state.get(BathroomBlock.ON)) return null;
                    if (!layer.get(BathroomBlock.MIDDLE)) {
                        return fall == height ? this : new Source(pos, state, spray, surface, fall);
                    }
                    other = other.up();
                    fall += 64;
                }
                return null;
            }
            if (world instanceof ClientWorld client && !client.isChunkLoaded(other)) return null;
            if (world.getBlockState(other) != state.with(BathroomBlock.SECONDARY, true)) return null;
            if (spray == BathroomSpray.BATH) {
                var tap = BathroomBlock.BathTap.at(world, pos, state);
                if (!tap.outlet()) return null;
                if (tap == BathroomBlock.BathTap.RIGHT_EDGE) {
                    return new Source(pos, state, spray, surface.offset(
                            state.get(BathroomBlock.FACING).rotateYCounterclockwise(), .5), fall);
                }
            }
            return this;
        }

        boolean loaded(ClientWorld world) {
            return world.isChunkLoaded(pos) && world.getBlockState(pos) == state;
        }
    }

    private static void tick(MinecraftClient client) {
        useWorld(client.world);
        if (owner == null || client.isPaused() || chunks.isEmpty() && nearby.isEmpty()) return;
        nearby.clear();
        Vec3d eye = client.gameRenderer.getCamera().getPos();
        var center = new ChunkPos(BlockPos.ofFloored(eye));
        // The furthest tap is just over one block from its origin. A 3x3
        // neighbourhood therefore contains every source in audible range.
        for (int x = center.x - 1; x <= center.x + 1; x++) {
            for (int z = center.z - 1; z <= center.z + 1; z++) {
                var sources = chunks.get(ChunkPos.toLong(x, z));
                if (sources == null) continue;
                for (Source original : sources.values()) {
                    if (!original.loaded(owner) || original.surface.squaredDistanceTo(eye) > (RANGE + 1) * (RANGE + 1)) continue;
                    var source = original.resolve(owner);
                    if (source == null) continue;
                    double distance = source.surface.squaredDistanceTo(eye);
                    if (distance > RANGE * RANGE) continue;
                    int i = 0;
                    while (i < nearby.size() && nearby.get(i).surface.squaredDistanceTo(eye) <= distance) i++;
                    if (i == MAX_VISIBLE) continue;
                    nearby.add(i, source);
                    if (nearby.size() > MAX_VISIBLE) nearby.remove(MAX_VISIBLE);
                }
            }
        }
        var sound = client.getSoundManager();
        var audible = nearby.subList(0, Math.min(nearby.size(), MAX_AUDIBLE));
        voices.entrySet().removeIf(entry -> {
            if (audible.contains(entry.getKey())) return false;
            sound.stop(entry.getValue());
            return true;
        });
        for (Source source : audible) {
            var voice = voices.get(source);
            if (voice != null && (owner.getTime() % 20 != 0 || sound.isPlaying(voice))) continue;
            var p = source.surface;
            boolean shower = source.spray == BathroomSpray.SHOWER;
            voice = new PositionedSoundInstance(SoundEvents.BLOCK_WATER_AMBIENT.getId(), SoundCategory.BLOCKS,
                    shower ? .19F : .12F, shower ? .91F : 1.1F, SoundInstance.createRandom(), true, 0,
                    SoundInstance.AttenuationType.LINEAR, p.x, p.y, p.z, false);
            voices.put(source, voice);
            sound.play(voice);
        }
    }
}
