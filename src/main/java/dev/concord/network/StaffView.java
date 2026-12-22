package dev.concord.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.List;

/** Workers and fuels as the structure screens (a mine's, a workshop's) and the People page show them. */
public final class StaffView {
    private StaffView() {
    }

    /** A worker's tool at their workplace (sim/Tools): its item ("": none), the share of its life left, and how much quicker it makes the work. */
    public record Tool(String item, float share, float speed) {
        public static final Tool NONE = new Tool("", 0, 1);
        public static final StreamCodec<ByteBuf, Tool> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Tool::item,
                ByteBufCodecs.FLOAT, Tool::share,
                ByteBufCodecs.FLOAT, Tool::speed,
                Tool::new);

        public boolean none() {
            return item.isEmpty();
        }
    }

    /** One worker: their skill, what they're doing (a whole lang key: concord.miner.digging), what's in their hands, and their tool there. */
    public record Worker(String name, String skill, String status, FarmViewPayload.Hands hands, Tool tool) {
        /** At a workplace whose work has no tool. */
        public Worker(String name, String skill, String status, FarmViewPayload.Hands hands) {
            this(name, skill, status, hands, Tool.NONE);
        }

        public static final StreamCodec<ByteBuf, Worker> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Worker::name,
                ByteBufCodecs.STRING_UTF8, Worker::skill,
                ByteBufCodecs.STRING_UTF8, Worker::status,
                FarmViewPayload.Hands.STREAM_CODEC, Worker::hands,
                Tool.STREAM_CODEC, Worker::tool,
                Worker::new);
    }

    /** A tool a workplace could take: its item, whether it may, how much quicker it makes the work, and how many the stockpiles it draws from hold. */
    public record Choice(String item, boolean allowed, float speed, long stock) {
        public static final StreamCodec<ByteBuf, Choice> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Choice::item,
                ByteBufCodecs.BOOL, Choice::allowed,
                ByteBufCodecs.FLOAT, Choice::speed,
                ByteBufCodecs.VAR_LONG, Choice::stock,
                Choice::new);
    }

    /** A workplace's workers, how many it wants, and the tools it could take (none: its work has no tools). */
    public record Staff(List<Worker> workers, int wanted, List<Choice> tools) {
        public Staff(List<Worker> workers, int wanted) {
            this(workers, wanted, List.of());
        }

        public static final StreamCodec<ByteBuf, Staff> STREAM_CODEC = StreamCodec.composite(
                Worker.STREAM_CODEC.apply(ByteBufCodecs.list()), Staff::workers,
                ByteBufCodecs.VAR_INT, Staff::wanted,
                Choice.STREAM_CODEC.apply(ByteBufCodecs.list()), Staff::tools,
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
