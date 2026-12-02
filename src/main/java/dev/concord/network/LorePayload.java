package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

/**
 * Server to client: how far the player's colony reads each mineral it has come across (the points
 * put in, sim.mining.Lore.COST reads it all), so mineral names everywhere show as far as they're read.
 */
public record LorePayload(Map<String, Double> done) implements CustomPacketPayload {
    public static final Type<LorePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "lore"));

    public static final StreamCodec<ByteBuf, LorePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.map(HashMap::new, ByteBufCodecs.STRING_UTF8, ByteBufCodecs.DOUBLE), LorePayload::done,
            LorePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
