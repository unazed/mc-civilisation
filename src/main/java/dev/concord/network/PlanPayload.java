package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: a workshop's planned rate for an import, as typed (items a game hour; "" for no plan). */
public record PlanPayload(BlockPos pos, String item, String rate) implements CustomPacketPayload {
    public static final Type<PlanPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "workshop_plan"));

    public static final StreamCodec<ByteBuf, PlanPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, PlanPayload::pos,
            ByteBufCodecs.STRING_UTF8, PlanPayload::item,
            ByteBufCodecs.STRING_UTF8, PlanPayload::rate,
            PlanPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
