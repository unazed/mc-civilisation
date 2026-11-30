package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: raise (+1) or lower (-1) a crop's share of a farm's mix by one step. */
public record FarmMixPayload(BlockPos farm, String crop, int step) implements CustomPacketPayload {
    public static final Type<FarmMixPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "farm_mix"));

    public static final StreamCodec<ByteBuf, FarmMixPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, FarmMixPayload::farm,
            ByteBufCodecs.STRING_UTF8, FarmMixPayload::crop,
            ByteBufCodecs.VAR_INT, FarmMixPayload::step,
            FarmMixPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
