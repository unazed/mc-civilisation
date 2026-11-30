package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/**
 * Client to server: change a policy for one settlement. With an empty policy id and
 * applyToAll set, copies all of that settlement's policies to every settlement in the colony.
 */
public record SetPolicyPayload(UUID settlement, String policy, String option, boolean applyToAll)
        implements CustomPacketPayload {

    public static final Type<SetPolicyPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "set_policy"));

    public static final StreamCodec<ByteBuf, SetPolicyPayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, SetPolicyPayload::settlement,
            ByteBufCodecs.stringUtf8(64), SetPolicyPayload::policy,
            ByteBufCodecs.stringUtf8(64), SetPolicyPayload::option,
            ByteBufCodecs.BOOL, SetPolicyPayload::applyToAll,
            SetPolicyPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
