package com.oliver.oikos;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.oliver.oikos.SwitchNetwork.*;
import static org.junit.jupiter.api.Assertions.*;

class SwitchPayloadTest {
    private static <T> void roundTrip(PacketCodec<PacketByteBuf, T> codec, T original) {
        var buf = new PacketByteBuf(Unpooled.buffer());
        try {
            codec.encode(buf, original);
            assertEquals(original, codec.decode(buf));
            assertFalse(buf.isReadable());
        } finally {
            buf.release();
        }
    }

    @Test void signedSlotNumbersAndUnicodeNamesSurviveTheWire() {
        var pos = new BlockPos(-12, 150, 5);
        roundTrip(Request.CODEC, new Request(CREATE));
        roundTrip(Open.CODEC, new Open(19, PLACED, pos, 1, "Étage", List.of(new Lamp(pos, pos.up(), true))));
        roundTrip(Apply.CODEC, new Apply(19, false, 1, "Étage", List.of(pos), SwitchSlots.AUTO, 0));
        roundTrip(Apply.CODEC, new Apply(19, true, 1, "Étage", List.of(pos), 40, 567));
        roundTrip(Response.CODEC, new Response(19, Result.SAVED, 40));
        roundTrip(Response.CODEC, new Response(19, Result.INVALID, SwitchSlots.AUTO));
    }

    @Test void rejectTruncatedOrOversizedLinkLists() {
        var buf = new PacketByteBuf(Unpooled.buffer());
        try {
            Apply.CODEC.encode(buf, new Apply(1, false, 1, "", List.of(BlockPos.ORIGIN), SwitchSlots.AUTO, 0));
            buf.writerIndex(buf.writerIndex() - 1);
            assertThrows(DecoderException.class, () -> Apply.CODEC.decode(buf));
            buf.clear();
            Apply.CODEC.encode(buf, new Apply(1, false, 1, "",
                    java.util.Collections.nCopies(SwitchData.MAX_LIGHTS + 1, BlockPos.ORIGIN), SwitchSlots.AUTO, 0));
            assertThrows(DecoderException.class, () -> Apply.CODEC.decode(buf));
        } finally {
            buf.release();
        }
    }
}
