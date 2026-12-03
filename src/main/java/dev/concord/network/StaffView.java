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

    /** A grouped import's member: its item id, how many the stockpiles the structure takes from hold, whether it's allowed, and what it burns for (ticks; 0 if not fuel). */
    public record Member(String item, long stock, boolean allowed, int burn) {
        public static final StreamCodec<ByteBuf, Member> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Member::item,
                ByteBufCodecs.VAR_LONG, Member::stock,
                ByteBufCodecs.BOOL, Member::allowed,
                ByteBufCodecs.VAR_INT, Member::burn,
                Member::new);
    }

    /** A grouped import (its id, "concord:fuel") and its members, the allowed ones first in priority order. */
    public record Group(String id, List<Member> members) {
        public static final StreamCodec<ByteBuf, Group> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Group::id,
                Member.STREAM_CODEC.apply(ByteBufCodecs.list()), Group::members,
                Group::new);

        public long allowedCount() {
            return members.stream().filter(Member::allowed).count();
        }
    }
}
