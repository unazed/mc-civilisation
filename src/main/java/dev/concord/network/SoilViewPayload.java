package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Server to a player holding the soil probe, once a second: every settlement plot around them, its
 * water level, the level water nearby or the climate holds it at, how far the nearest water and the
 * nearest wet channel are (blocks; 0 none in reach), and what it loses a day (L).
 */
public record SoilViewPayload(List<Plot> plots) implements CustomPacketPayload {
    public static final Type<SoilViewPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "soil_view"));

    public record Plot(BlockPos pos, int level, int held, int water, int channel, int litres) {
        public static final StreamCodec<ByteBuf, Plot> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Plot::pos,
                ByteBufCodecs.VAR_INT, Plot::level,
                ByteBufCodecs.VAR_INT, Plot::held,
                ByteBufCodecs.VAR_INT, Plot::water,
                ByteBufCodecs.VAR_INT, Plot::channel,
                ByteBufCodecs.VAR_INT, Plot::litres,
                Plot::new);
    }

    public static final StreamCodec<ByteBuf, SoilViewPayload> STREAM_CODEC = StreamCodec.composite(
            Plot.STREAM_CODEC.apply(ByteBufCodecs.list()), SoilViewPayload::plots,
            SoilViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
