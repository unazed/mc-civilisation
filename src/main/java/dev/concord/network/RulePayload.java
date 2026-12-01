package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client to server: a change to a farm's rules for sharing out a good, from the farm screen.
 * Actions on the rule at index: "remove", "up", "down", "to" (arg: a destination's id), "kind"
 * (arg: a Distribution.Kind), "value" (arg: a number: units a day, or a share from 0 to 1). "add"
 * (arg: a destination's id) adds a rule at the end.
 */
public record RulePayload(BlockPos farm, String good, int index, String action, String arg) implements CustomPacketPayload {
    public static final Type<RulePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "rule"));

    public static final StreamCodec<ByteBuf, RulePayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, RulePayload::farm,
            ByteBufCodecs.STRING_UTF8, RulePayload::good,
            ByteBufCodecs.VAR_INT, RulePayload::index,
            ByteBufCodecs.STRING_UTF8, RulePayload::action,
            ByteBufCodecs.STRING_UTF8, RulePayload::arg,
            RulePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
