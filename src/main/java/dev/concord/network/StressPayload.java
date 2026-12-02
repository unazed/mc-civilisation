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
 * Server to a player holding the tachometer: every part of the rotational networks around them,
 * its load (torque over rating, 0 unrated), rpm and torque (N·m); the links between them; and the
 * ends of any jam.
 */
public record StressPayload(List<Entry> parts, List<Link> links, List<BlockPos> jams, boolean pinned) implements CustomPacketPayload {
    public static final Type<StressPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "stress"));

    public record Entry(BlockPos pos, float load, float rpm, float torque) {
        public static final StreamCodec<ByteBuf, Entry> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Entry::pos,
                ByteBufCodecs.FLOAT, Entry::load,
                ByteBufCodecs.FLOAT, Entry::rpm,
                ByteBufCodecs.FLOAT, Entry::torque,
                Entry::new);
    }

    /** Two parts joined (along an axle, or meshing). */
    public record Link(BlockPos a, BlockPos b) {
        public static final StreamCodec<ByteBuf, Link> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Link::a, BlockPos.STREAM_CODEC, Link::b, Link::new);
    }

    public static final StreamCodec<ByteBuf, StressPayload> STREAM_CODEC = StreamCodec.composite(
            Entry.STREAM_CODEC.apply(ByteBufCodecs.list()), StressPayload::parts,
            Link.STREAM_CODEC.apply(ByteBufCodecs.list()), StressPayload::links,
            BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), StressPayload::jams,
            ByteBufCodecs.BOOL, StressPayload::pinned,
            StressPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
