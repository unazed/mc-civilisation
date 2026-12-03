package dev.concord.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.List;

/** Workers and fuels as the structure screens (a mine's, a workshop's) and the People page show them. */
public final class StaffView {
    private StaffView() {
    }

    /** One worker: their skill, what they're doing (a whole lang key: concord.miner.digging), and what's in their hands. */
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

    /** A fuel a structure could burn: its item id, the loaves one bakes, how many the stockpiles it takes from hold, and whether it's allowed. */
    public record Fuel(String item, double loaves, long stock, boolean allowed) {
        public static final StreamCodec<ByteBuf, Fuel> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Fuel::item,
                ByteBufCodecs.DOUBLE, Fuel::loaves,
                ByteBufCodecs.VAR_LONG, Fuel::stock,
                ByteBufCodecs.BOOL, Fuel::allowed,
                Fuel::new);
    }
}
