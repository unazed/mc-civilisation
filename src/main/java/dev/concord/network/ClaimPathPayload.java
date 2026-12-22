package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Server to client: the chunks a claim would take, in order, until it has a group of wanted ones that touch; none if it
 * can't get them all. The ticks that takes, how many of them its people allow now, and the people all of them need.
 */
public record ClaimPathPayload(List<Long> group, List<Long> path, long ticks, int allowed, int people) implements CustomPacketPayload {
    public static final Type<ClaimPathPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "claim_path"));
    public static final StreamCodec<ByteBuf, ClaimPathPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_LONG.apply(ByteBufCodecs.list()), ClaimPathPayload::group,
            ByteBufCodecs.VAR_LONG.apply(ByteBufCodecs.list()), ClaimPathPayload::path,
            ByteBufCodecs.VAR_LONG, ClaimPathPayload::ticks,
            ByteBufCodecs.VAR_INT, ClaimPathPayload::allowed,
            ByteBufCodecs.VAR_INT, ClaimPathPayload::people,
            ClaimPathPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
