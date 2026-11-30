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
 * Client to server, from the debug edit screen. field: "food", "fatigue", "strain", "hours",
 * "farmer", "scholar", "tenure" (changed by delta), "timetable" (set to value), "pin" (toggle) or
 * "refresh".
 */
public record VillagerDebugActionPayload(UUID villager, String field, double delta, String value) implements CustomPacketPayload {
    public static final Type<VillagerDebugActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "villager_debug_action"));

    public static final StreamCodec<ByteBuf, VillagerDebugActionPayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, VillagerDebugActionPayload::villager,
            ByteBufCodecs.STRING_UTF8, VillagerDebugActionPayload::field,
            ByteBufCodecs.DOUBLE, VillagerDebugActionPayload::delta,
            ByteBufCodecs.STRING_UTF8, VillagerDebugActionPayload::value,
            VillagerDebugActionPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
