package dev.concord.network;

import dev.concord.Concord;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Server to client: details of a structure clicked on the map, as ready-made lines (title first),
 * and whether the viewer may travel there (their own Town Hall).
 */
public record StructureInfoPayload(BlockPos pos, List<Component> lines, boolean travel) implements CustomPacketPayload {
    public static final Type<StructureInfoPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "structure_info"));

    public static final StreamCodec<RegistryFriendlyByteBuf, StructureInfoPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, StructureInfoPayload::pos,
            ComponentSerialization.TRUSTED_STREAM_CODEC.apply(ByteBufCodecs.list(64)), StructureInfoPayload::lines,
            ByteBufCodecs.BOOL, StructureInfoPayload::travel,
            StructureInfoPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
