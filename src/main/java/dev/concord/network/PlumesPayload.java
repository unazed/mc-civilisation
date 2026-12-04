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
 * once a second: every flue vent breathing out near them, for it to draw the smoke. Without the
 * addon nothing asks, and nothing is sent.
 */
public record PlumesPayload(List<Plume> plumes) implements CustomPacketPayload {
    public static final Type<PlumesPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "plumes"));

    /**
     * A vent: the open cell it breathes into, the side of its flue it's on (Direction ordinal, from
     * the flue to that cell), what comes out (g/s), how hot (°C), the share of it that's smoke (0 to
     * 1), and the flue's bore (m).
     */
    public record Plume(BlockPos at, int side, float flow, float celsius, float smoke, float bore) {
        public static final StreamCodec<ByteBuf, Plume> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Plume::at, ByteBufCodecs.VAR_INT, Plume::side, ByteBufCodecs.FLOAT, Plume::flow,
                ByteBufCodecs.FLOAT, Plume::celsius, ByteBufCodecs.FLOAT, Plume::smoke, ByteBufCodecs.FLOAT, Plume::bore, Plume::new);
    }

    public static final StreamCodec<ByteBuf, PlumesPayload> STREAM_CODEC = StreamCodec.composite(
            Plume.STREAM_CODEC.apply(ByteBufCodecs.list()), PlumesPayload::plumes, PlumesPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
