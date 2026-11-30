package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/** Server to client: open a House's screen with its floor, capacity rule and every bed. */
public record HouseViewPayload(String settlement, int floorArea, int capacity, double firstArea,
                               double extraArea, List<Slot> slots) implements CustomPacketPayload {

    /** A bed: both halves, its state (Homes.State ordinal) and who lives there. */
    public record Slot(BlockPos head, BlockPos foot, int state, String resident) {
        public static final StreamCodec<ByteBuf, Slot> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Slot::head,
                BlockPos.STREAM_CODEC, Slot::foot,
                ByteBufCodecs.VAR_INT, Slot::state,
                ByteBufCodecs.STRING_UTF8, Slot::resident,
                Slot::new);
    }

    public static final Type<HouseViewPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "house_view"));

    public static final StreamCodec<ByteBuf, HouseViewPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, HouseViewPayload::settlement,
            ByteBufCodecs.VAR_INT, HouseViewPayload::floorArea,
            ByteBufCodecs.VAR_INT, HouseViewPayload::capacity,
            ByteBufCodecs.DOUBLE, HouseViewPayload::firstArea,
            ByteBufCodecs.DOUBLE, HouseViewPayload::extraArea,
            Slot.STREAM_CODEC.apply(ByteBufCodecs.list()), HouseViewPayload::slots,
            HouseViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
