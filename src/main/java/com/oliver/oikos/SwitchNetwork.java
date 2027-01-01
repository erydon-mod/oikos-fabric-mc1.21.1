package com.oliver.oikos;

import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The client proposes links. Only the server chooses targets and creates or replaces items. */
public final class SwitchNetwork {
    private static <T extends CustomPayload> CustomPayload.Id<T> channel(String path) {
        return new CustomPayload.Id<>(Identifier.of(Oikos.MOD_ID, path));
    }

    // The original open channel has different packet layouts in each direction.
    public static final CustomPayload.Id<Request> REQUEST = channel("switch_open");
    public static final CustomPayload.Id<Open> OPEN = channel("switch_open");
    public static final CustomPayload.Id<Apply> APPLY = channel("switch_apply");
    public static final CustomPayload.Id<Response> RESULT = channel("switch_result");

    public record Request(int slot) implements CustomPayload {
        @Override public Id<Request> getId() { return REQUEST; }
        static final PacketCodec<PacketByteBuf, Request> CODEC = PacketCodec.of(
                (packet, buf) -> buf.writeByte(packet.slot), buf -> new Request(buf.readByte()));
    }

    public record Lamp(BlockPos key, BlockPos body, boolean linked) {}

    public record Open(int id, int slot, BlockPos origin, int style, String name, List<Lamp> lamps) implements CustomPayload {
        @Override public Id<Open> getId() { return OPEN; }
        static final PacketCodec<PacketByteBuf, Open> CODEC = PacketCodec.of(Open::write, Open::read);

        private void write(PacketByteBuf buf) {
            buf.writeInt(id);
            buf.writeByte(slot);
            buf.writeBlockPos(origin);
            buf.writeByte(style);
            buf.writeString(name, SwitchData.MAX_NAME);
            buf.writeVarInt(lamps.size());
            for (var lamp : lamps) {
                buf.writeBlockPos(lamp.key);
                buf.writeBlockPos(lamp.body);
                buf.writeBoolean(lamp.linked);
            }
        }

        private static Open read(PacketByteBuf buf) {
            int id = buf.readInt(), slot = buf.readByte();
            var origin = buf.readBlockPos();
            int style = buf.readUnsignedByte();
            String name = buf.readString(SwitchData.MAX_NAME);
            int size = buf.readVarInt();
            if (size < 0 || size > SwitchSurvey.MAX_FOUND + SwitchData.MAX_LIGHTS || buf.readableBytes() != size * 17)
                throw new io.netty.handler.codec.DecoderException("Invalid switch survey");
            var lamps = new ArrayList<Lamp>(size);
            for (int i = 0; i < size; i++) lamps.add(new Lamp(buf.readBlockPos(), buf.readBlockPos(), buf.readBoolean()));
            return new Open(id, slot, origin, style, name, List.copyOf(lamps));
        }
    }

    public record Apply(int id, boolean save, int style, String name, List<BlockPos> targets, int requested,
                        int preview) implements CustomPayload {
        @Override public Id<Apply> getId() { return APPLY; }
        static final PacketCodec<PacketByteBuf, Apply> CODEC = PacketCodec.of(Apply::write, Apply::read);

        private void write(PacketByteBuf buf) {
            buf.writeInt(id);
            buf.writeBoolean(save);
            buf.writeByte(style);
            buf.writeString(name, SwitchData.MAX_NAME);
            buf.writeByte(targets.size());
            targets.forEach(buf::writeBlockPos);
            if (requested != SwitchSlots.AUTO) {
                buf.writeByte(requested);
                buf.writeInt(preview);
            }
        }

        private static Apply read(PacketByteBuf buf) {
            int id = buf.readInt();
            boolean save = buf.readBoolean();
            int style = buf.readUnsignedByte();
            String name = buf.readString(SwitchData.MAX_NAME);
            int size = buf.readUnsignedByte();
            int extra = buf.readableBytes() - size * Long.BYTES;
            if (size < 1 || size > SwitchData.MAX_LIGHTS || extra != 0 && extra != 1 + Integer.BYTES)
                throw new io.netty.handler.codec.DecoderException("Invalid switch links");
            var targets = new ArrayList<BlockPos>(size);
            for (int i = 0; i < size; i++) targets.add(buf.readBlockPos());
            int requested = extra == 0 ? SwitchSlots.AUTO : buf.readByte();
            int preview = extra == 0 ? 0 : buf.readInt();
            return new Apply(id, save, style, name, List.copyOf(targets), requested, preview);
        }
    }

    public record Response(int id, Result result, int slot) implements CustomPayload {
        @Override public Id<Response> getId() { return RESULT; }
        static final PacketCodec<PacketByteBuf, Response> CODEC = PacketCodec.of(Response::write, Response::read);
        private void write(PacketByteBuf buf) {
            buf.writeInt(id);
            buf.writeEnumConstant(result);
            if (result == Result.SAVED) buf.writeByte(slot);
        }

        private static Response read(PacketByteBuf buf) {
            return new Response(buf.readInt(), buf.readEnumConstant(Result.class),
                    buf.isReadable() ? buf.readByte() : SwitchSlots.AUTO);
        }
    }

    public static final int CREATE = -2, PLACED = -1;
    public enum Result { SAVED, TESTED, FULL, INVALID, UNAVAILABLE }

    private record Reply(Result result, int slot) {
        Reply(Result result) { this(result, SwitchSlots.AUTO); }
    }

    private record Source(int slot, @Nullable BlockPos placed, int key, int style, @Nullable SwitchData data) {}
    private record Session(int id, Source source, Identifier dimension, BlockPos origin,
                           Set<BlockPos> allowed, int openedAt, int testedAt, SwitchSlots slots) {
        Session tested(int age) {
            return new Session(id, source, dimension, origin, allowed, openedAt, age, slots);
        }
    }
    private static final Map<ServerPlayerEntity, Session> sessions = new HashMap<>();
    private static int sequence;
    private SwitchNetwork() {}

    static void register() {
        ServerPlayerEvents.AFTER_RESPAWN.register((old, replacement, alive) -> sessions.remove(old));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> sessions.remove(handler.player));
        PayloadTypeRegistry.playC2S().register(REQUEST, Request.CODEC);
        PayloadTypeRegistry.playC2S().register(APPLY, Apply.CODEC);
        PayloadTypeRegistry.playS2C().register(OPEN, Open.CODEC);
        PayloadTypeRegistry.playS2C().register(RESULT, Response.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(REQUEST, (request, context) -> {
            if (request.slot != PLACED) open(context.player(), request.slot, null);
        });
        ServerPlayNetworking.registerGlobalReceiver(APPLY, (packet, context) -> {
            var player = context.player();
            var session = sessions.get(player);
            if (session == null || session.id != packet.id) return;
            Reply reply;
            if (!packet.save && player.age == session.testedAt) {
                reply = new Reply(Result.UNAVAILABLE);
            } else {
                if (!packet.save) sessions.put(player, session.tested(player.age));
                reply = apply(player, session, packet.save, packet.style, packet.name, packet.targets,
                        packet.requested, packet.preview);
            }
            if (reply.result == Result.SAVED) sessions.remove(player);
            ServerPlayNetworking.send(player, new Response(packet.id, reply.result, reply.slot));
        });
    }

    private static boolean canUse(ServerPlayerEntity player, BlockPos pos) {
        var world = player.getServerWorld();
        return player.isAlive() && player.canModifyBlocks() && !player.isSpectator()
                && world.isInBuildLimit(pos) && world.isChunkLoaded(pos)
                && pos.isWithinDistance(player.getPos(), 7) && world.canPlayerModifyAt(player, pos);
    }

    private static @Nullable Source source(ServerPlayerEntity player, int slot, @Nullable BlockPos placed, int key) {
        if (!player.isAlive() || player.isSpectator() || !player.canModifyBlocks()
                || player.currentScreenHandler != player.playerScreenHandler) return null;
        if (slot == CREATE) return player.isCreative() ? new Source(slot, null, 0, 0, null) : null;
        if (slot == PLACED && placed != null && canUse(player, placed)
                && player.getServerWorld().getBlockEntity(placed) instanceof SwitchBlockEntity entity) {
            int index = Oikos.SWITCHES.indexOf(entity.getCachedState().getBlock());
            if (index < 0 || key < 0 || key >= entity.getCachedState().get(SwitchBlock.COUNT)) return null;
            return new Source(slot, placed.toImmutable(), key, index, entity.data(key));
        }
        if (!SwitchRack.vanillaSlot(slot) && SwitchRack.rackIndex(slot) < 0) return null;
        var stack = SwitchRack.stack(player, slot);
        if (stack.getCount() != 1 || !(stack.getItem() instanceof SwitchItem item)) return null;
        return new Source(slot, null, 0, Oikos.SWITCHES.indexOf(item.getBlock()), SwitchData.read(stack));
    }

    public static void open(ServerPlayerEntity player, int slot, @Nullable BlockPos placed) {
        open(player, slot, placed, 0);
    }

    static void open(ServerPlayerEntity player, int slot, @Nullable BlockPos placed, int key) {
        var world = player.getServerWorld();
        var previous = sessions.get(player);
        if (previous != null && previous.openedAt == player.age) return;
        var source = source(player, slot, placed, key);
        if (source == null || !ServerPlayNetworking.canSend(player, OPEN)) return;
        var origin = player.getBlockPos();
        var dim = world.getRegistryKey().getValue();
        if (source.data != null && !dim.equals(source.data.dimension())) {
            player.sendMessage(Text.translatable("oikos.switch.dimension"), true);
            return;
        }
        var lights = SwitchSurvey.discover(world, origin);
        var linked = new java.util.HashSet<BlockPos>();
        // Keep previously linked lamps even if the editor has moved or the door was closed.
        if (source.data != null) for (var pos : source.data.lights()) {
            if (lights.containsKey(pos)) {
                linked.add(pos);
                continue;
            }
            var fixture = SwitchLights.resolve(world, pos);
            if (fixture != null && lights.containsKey(fixture.anchor())) {
                linked.add(fixture.anchor());
            } else {
                lights.put(pos, fixture == null ? pos : fixture.bottom());
                linked.add(pos);
            }
        }
        var session = new Session(++sequence, source, dim, origin, Set.copyOf(lights.keySet()), player.age, -1, new SwitchSlots());
        sessions.put(player, session);
        var lamps = new ArrayList<Lamp>(lights.size());
        lights.forEach((anchor, body) -> lamps.add(new Lamp(anchor, body, linked.contains(anchor))));
        ServerPlayNetworking.send(player, new Open(session.id, slot, origin, source.style,
                source.data == null ? "" : source.data.name(), List.copyOf(lamps)));
    }

    private static Reply apply(ServerPlayerEntity player, Session session, boolean save, int style,
                                String name, List<BlockPos> targets, int requested, int preview) {
        var world = player.getServerWorld();
        var src = session.source;
        var mount = src.placed == null ? session.origin : src.placed;
        if (player.age - session.openedAt > 20 * 60 * 10
                || !world.getRegistryKey().getValue().equals(session.dimension)
                || !session.origin.isWithinDistance(player.getPos(), 8)
                || !src.equals(source(player, src.slot, src.placed, src.key))
                || !session.allowed.containsAll(targets) || !near(mount, targets)) return new Reply(Result.INVALID);
        if (requested != SwitchSlots.AUTO && (!save || src.slot != CREATE)) return new Reply(Result.INVALID);
        if (!save) return new Reply(SwitchLights.toggle(player, targets) ? Result.TESTED : Result.UNAVAILABLE);
        if (style < 0 || style >= Oikos.SWITCHES.size() || !SwitchData.validName(name)) return new Reply(Result.INVALID);
        for (var pos : targets) {
            if (src.data != null && src.data.lights().contains(pos)) continue;
            if (!world.isChunkLoaded(pos) || !world.canPlayerModifyAt(player, pos)
                    || SwitchLights.anchor(world, pos) == null) return new Reply(Result.UNAVAILABLE);
        }
        var data = new SwitchData(name, targets, session.dimension);
        int dest = src.slot;
        if (src.slot == PLACED) {
            if (style != src.style || !(world.getBlockEntity(mount) instanceof SwitchBlockEntity be)) return new Reply(Result.INVALID);
            be.setData(src.key, data);
        } else {
            if (src.slot == CREATE) {
                dest = session.slots.destination(world.getRegistryManager(), requested, preview, SwitchRack.extraSlots(player),
                        i -> SwitchRack.stack(player, i));
                if (dest == SwitchSlots.AUTO) return new Reply(Result.FULL);
            }
            var old = SwitchRack.stack(player, dest);
            ItemStack stack = new ItemStack(Oikos.SWITCHES.get(style));
            if (src.slot != CREATE) stack.applyChanges(old.getComponentChanges());
            data.write(stack);
            if (!SwitchRack.write(player, dest, stack)) return new Reply(Result.UNAVAILABLE);
            if (src.slot == CREATE && !old.isEmpty()) {
                var dropped = player.dropItem(old, false, true);
                if (dropped != null) {
                    dropped.setPosition(player.getPos());
                    dropped.setVelocity(0, 0, 0);
                }
            }
        }
        return new Reply(Result.SAVED, dest);
    }

    static boolean inReach(BlockPos origin, BlockPos address) {
        return address.getSquaredDistance(origin) <= 48 * 48;
    }

    static boolean near(BlockPos origin, List<BlockPos> targets) {
        return targets.stream().allMatch(pos -> inReach(origin, pos));
    }

    static boolean toggle(ServerPlayerEntity player, BlockPos pos, int key) {
        if (!canUse(player, pos) || !(player.getServerWorld().getBlockEntity(pos) instanceof SwitchBlockEntity be)) return false;
        if (key < 0 || key >= be.getCachedState().get(SwitchBlock.COUNT)) return false;
        var data = be.data(key);
        if (data != null && player.getServerWorld().getRegistryKey().getValue().equals(data.dimension())
                && near(pos, data.lights()) && SwitchLights.toggle(player, data.lights())) return true;
        player.sendMessage(Text.translatable("oikos.switch.unavailable"), true);
        return false;
    }
}
