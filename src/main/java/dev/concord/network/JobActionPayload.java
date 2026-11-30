package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Client to server: a change on the admin menu's Jobs or People page (see Jobs.act). */
public record JobActionPayload(UUID settlement, BlockPos pos, UUID villager, String action) implements CustomPacketPayload {
    public static final UUID NONE = new UUID(0, 0);

    public static final Type<JobActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "job_action"));

    public static final StreamCodec<ByteBuf, JobActionPayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, JobActionPayload::settlement,
            BlockPos.STREAM_CODEC, JobActionPayload::pos,
            UUIDUtil.STREAM_CODEC, JobActionPayload::villager,
            ByteBufCodecs.STRING_UTF8, JobActionPayload::action,
            JobActionPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
