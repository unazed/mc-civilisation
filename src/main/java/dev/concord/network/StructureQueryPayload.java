package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: a structure was clicked on the map; send its details. */
public record StructureQueryPayload(BlockPos pos) implements CustomPacketPayload {
    public static final Type<StructureQueryPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "structure_query"));

    public static final StreamCodec<ByteBuf, StructureQueryPayload> STREAM_CODEC =
            BlockPos.STREAM_CODEC.map(StructureQueryPayload::new, StructureQueryPayload::pos);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
