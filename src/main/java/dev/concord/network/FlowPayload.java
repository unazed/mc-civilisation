package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client to server: a change to a workshop's flow (settlement/Workshops.edit): "recipe" (a: the
 * group, b: the recipe, "" to infer it), "machine" (the same for one: a its BlockPos as a long), "send" (a: a group or container, b: the places
 * its thing c goes to, commas between) and "bring" (the same for where it comes from), "auto",
 * "name" (a: a machine's or container's BlockPos as a long, b: its name, "" for none).
 */
public record FlowPayload(BlockPos pos, String action, String a, String b, String c) implements CustomPacketPayload {
    public static final Type<FlowPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "workshop_flow"));

    public static final StreamCodec<ByteBuf, FlowPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, FlowPayload::pos,
            ByteBufCodecs.STRING_UTF8, FlowPayload::action,
            ByteBufCodecs.STRING_UTF8, FlowPayload::a,
            ByteBufCodecs.STRING_UTF8, FlowPayload::b,
            ByteBufCodecs.STRING_UTF8, FlowPayload::c,
            FlowPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
