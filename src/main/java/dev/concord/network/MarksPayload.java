package dev.concord.network;

import dev.concord.Concord;
import dev.concord.room.Box;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Server to client: a controller's saved boxes and its room (flood-filled open cells, packed
 * with RoomScanner.pack), so the marking tool can draw them. room is empty if the structure is malformed.
 * For an open-air structure (a farm), room is its plots in range and range holds its range boundary.
 */
public record MarksPayload(String dimension, BlockPos controller, List<Box> boxes, List<Long> room, List<Box> range)
        implements CustomPacketPayload {

    public static final StreamCodec<ByteBuf, Box> BOX_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Box::minX,
            ByteBufCodecs.VAR_INT, Box::minY,
            ByteBufCodecs.VAR_INT, Box::minZ,
            ByteBufCodecs.VAR_INT, Box::maxX,
            ByteBufCodecs.VAR_INT, Box::maxY,
            ByteBufCodecs.VAR_INT, Box::maxZ,
            Box::new);

    public static final Type<MarksPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "marks"));

    public static final StreamCodec<ByteBuf, MarksPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, MarksPayload::dimension,
            BlockPos.STREAM_CODEC, MarksPayload::controller,
            BOX_CODEC.apply(ByteBufCodecs.list()), MarksPayload::boxes,
            ByteBufCodecs.VAR_LONG.apply(ByteBufCodecs.list()), MarksPayload::room,
            BOX_CODEC.apply(ByteBufCodecs.list()), MarksPayload::range,
            MarksPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
