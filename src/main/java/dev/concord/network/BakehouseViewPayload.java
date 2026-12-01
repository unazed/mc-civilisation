package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Server to client: open a bakehouse's screen. problem is a translation key ("" if it works);
 * staff lists who works it (wanted is how many it staffs: one a station).
 */
public record BakehouseViewPayload(BlockPos pos, FarmViewPayload.Place place, String problem, Staff staff, Works works,
                                   FarmViewPayload.Sharing sharing) implements CustomPacketPayload {

    /** One baker: their skill, what they're doing (fetching, milling, baking, hauling, waiting, off_duty, away), and what's in their hands. */
    public record Worker(String name, String skill, String status, FarmViewPayload.Hands hands) {
        public static final StreamCodec<ByteBuf, Worker> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Worker::name,
                ByteBufCodecs.STRING_UTF8, Worker::skill,
                ByteBufCodecs.STRING_UTF8, Worker::status,
                FarmViewPayload.Hands.STREAM_CODEC, Worker::hands,
                Worker::new);
    }

    public record Staff(List<Worker> workers, int wanted) {
        public static final StreamCodec<ByteBuf, Staff> STREAM_CODEC = StreamCodec.composite(
                Worker.STREAM_CODEC.apply(ByteBufCodecs.list()), Staff::workers,
                ByteBufCodecs.VAR_INT, Staff::wanted,
                Staff::new);
    }

    /** A fuel the bakehouse could burn: its item id, the loaves one bakes, how many the stockpiles it takes from hold, and whether it's allowed. */
    public record Fuel(String item, double loaves, long stock, boolean allowed) {
        public static final StreamCodec<ByteBuf, Fuel> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Fuel::item,
                ByteBufCodecs.DOUBLE, Fuel::loaves,
                ByteBufCodecs.VAR_LONG, Fuel::stock,
                ByteBufCodecs.BOOL, Fuel::allowed,
                Fuel::new);
    }

    /** What it works with: its stations, the loaves its ovens' leftover heat would bake, and its fuels, the longest-burning first. */
    public record Works(int querns, int ovens, double heatLoaves, List<Fuel> fuels) {
        public static final StreamCodec<ByteBuf, Works> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Works::querns,
                ByteBufCodecs.VAR_INT, Works::ovens,
                ByteBufCodecs.DOUBLE, Works::heatLoaves,
                Fuel.STREAM_CODEC.apply(ByteBufCodecs.list()), Works::fuels,
                Works::new);
    }

    public String settlement() {
        return place.settlement();
    }

    public String name() {
        return place.name();
    }

    public static final Type<BakehouseViewPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "bakehouse_view"));

    public static final StreamCodec<ByteBuf, BakehouseViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, BakehouseViewPayload::pos,
            FarmViewPayload.Place.STREAM_CODEC, BakehouseViewPayload::place,
            ByteBufCodecs.STRING_UTF8, BakehouseViewPayload::problem,
            Staff.STREAM_CODEC, BakehouseViewPayload::staff,
            Works.STREAM_CODEC, BakehouseViewPayload::works,
            FarmViewPayload.Sharing.STREAM_CODEC, BakehouseViewPayload::sharing,
            BakehouseViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
