package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Client to server: what a settlement's coins are called ("" for by their metal) and what's struck on them (sim/coin/CoinFace). */
public record CoinDesignPayload(UUID settlement, String name, String face) implements CustomPacketPayload {
    public static final Type<CoinDesignPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "coin_design"));

    public static final StreamCodec<ByteBuf, CoinDesignPayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, CoinDesignPayload::settlement,
            ByteBufCodecs.stringUtf8(256), CoinDesignPayload::name,
            ByteBufCodecs.stringUtf8(256), CoinDesignPayload::face,
            CoinDesignPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
