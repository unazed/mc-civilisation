package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/** Server to client: draw these walks in the world for a while, through walls. */
public record WalkTracePayload(List<Leg> legs) implements CustomPacketPayload {
    public static final int HOME_TO_HALL = 0, HALL_TO_WORK = 1, WORK_TO_STOCKPILE = 2;

    /** One walk: which it is (its colour), and the blocks stood in along the way, in order. */
    public record Leg(int kind, List<BlockPos> nodes) {
        public static final StreamCodec<ByteBuf, Leg> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Leg::kind,
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), Leg::nodes,
                Leg::new);
    }

    public static final Type<WalkTracePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "walk_trace"));

    public static final StreamCodec<ByteBuf, WalkTracePayload> STREAM_CODEC = StreamCodec.composite(
            Leg.STREAM_CODEC.apply(ByteBufCodecs.list()), WalkTracePayload::legs,
            WalkTracePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
