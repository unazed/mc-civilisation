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
 * Server to a player whose client has the visuals addon (it said so with {@link VisualsHelloPayload}),
 * once a second: every flue vent breathing out near them, for it to draw the smoke, and every hot
 * body (a firebox's shell, an oven), for the air shimmering over it. Without the addon nothing asks,
 * and nothing is sent.
 */
public record PlumesPayload(List<Plume> plumes, List<Haze> hazes) implements CustomPacketPayload {
    public static final Type<PlumesPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "plumes"));

    /**
     * A vent: the open cell it breathes into, the side of its flue it's on (Direction ordinal, from
     * the flue to that cell), what comes out (g/s), how hot (°C), the share of it that's smoke (0 to
     * 1), the flue's bore (m), and the wind there (m/s; none indoors) and where it blows from
     * (compass bearing, radians: see sim.wind.Wind).
     */
    public record Plume(BlockPos at, int side, float flow, float celsius, float smoke, float bore, float wind, float from) {
        public static final StreamCodec<ByteBuf, Plume> STREAM_CODEC = StreamCodec.of((buf, p) -> {
            BlockPos.STREAM_CODEC.encode(buf, p.at());
            ByteBufCodecs.VAR_INT.encode(buf, p.side());
            buf.writeFloat(p.flow());
            buf.writeFloat(p.celsius());
            buf.writeFloat(p.smoke());
            buf.writeFloat(p.bore());
            buf.writeFloat(p.wind());
            buf.writeFloat(p.from());
        }, buf -> new Plume(BlockPos.STREAM_CODEC.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), buf.readFloat(), buf.readFloat(),
                buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat()));
    }

    /** A hot body: where, and how hot its outside is (°C). */
    public record Haze(BlockPos at, float celsius) {
        public static final StreamCodec<ByteBuf, Haze> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Haze::at, ByteBufCodecs.FLOAT, Haze::celsius, Haze::new);
    }

    public static final StreamCodec<ByteBuf, PlumesPayload> STREAM_CODEC = StreamCodec.composite(
            Plume.STREAM_CODEC.apply(ByteBufCodecs.list()), PlumesPayload::plumes,
            Haze.STREAM_CODEC.apply(ByteBufCodecs.list()), PlumesPayload::hazes, PlumesPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
