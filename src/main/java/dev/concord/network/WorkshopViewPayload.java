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
 * Server to client: a workshop's screen. Its flow in theory (sim/process/Flow): nodes are imports
 * ("in"), machine groups ("group") and exports ("out"); links carry an item at a rate a game hour, in a
 * state (Flow.State's ordinal).
 */
public record WorkshopViewPayload(BlockPos pos, String name, String settlement, Header header, List<Node> nodes, List<Link> links,
                                  Staff staff, Lines lines) implements CustomPacketPayload {

    /** One machine of a group: where it is, its number among the workshop's of its type, and the recipe picked for it and the name given it ("" for none). */
    public record Each(BlockPos pos, int number, String pinned, String name) {
        public static final StreamCodec<ByteBuf, Each> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Each::pos,
                ByteBufCodecs.VAR_INT, Each::number,
                ByteBufCodecs.STRING_UTF8, Each::pinned,
                ByteBufCodecs.STRING_UTF8, Each::name,
                Each::new);
    }

    /**
     * A group as the chief changes it: the items it takes and makes, the recipes its machines could
     * run ("id|in,in|out,out"), the one picked for all of them ("" for none: inferred), and each machine.
     */
    public record Choice(String id, List<String> takes, List<String> makes, List<String> options, String pinned, List<Each> machines) {
        public static final StreamCodec<ByteBuf, Choice> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Choice::id,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Choice::takes,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Choice::makes,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Choice::options,
                ByteBufCodecs.STRING_UTF8, Choice::pinned,
                Each.STREAM_CODEC.apply(ByteBufCodecs.list()), Choice::machines,
                Choice::new);
    }

    /** One of its containers: its number among those of its block (0: the only one), the name given it ("" for none) and what's in it, most first. */
    public record Box(BlockPos pos, int number, String name, List<FarmViewPayload.Held> holds) {
        public static final StreamCodec<ByteBuf, Box> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Box::pos,
                ByteBufCodecs.VAR_INT, Box::number,
                ByteBufCodecs.STRING_UTF8, Box::name,
                FarmViewPayload.Held.STREAM_CODEC.apply(ByteBufCodecs.list()), Box::holds,
                Box::new);

        /** Its box's id in the flow (sim/process/Box). */
        public String id() {
            return dev.concord.sim.process.Box.PREFIX + pos.asLong();
        }
    }

    /** custom: some of the lines are the chief's (false: every maker feeds every taker, and nothing's linked to a container). */
    public record Lines(boolean custom, List<Choice> groups, List<Box> boxes) {
        public static final StreamCodec<ByteBuf, Lines> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, Lines::custom,
                Choice.STREAM_CODEC.apply(ByteBufCodecs.list()), Lines::groups,
                Box.STREAM_CODEC.apply(ByteBufCodecs.list()), Lines::boxes,
                Lines::new);

        public Choice of(String group) {
            for (Choice c : groups) if (c.id().equals(group)) return c;
            return null;
        }

        public Box box(String id) {
            for (Box b : boxes) if (b.id().equals(id)) return b;
            return null;
        }
    }

    /** Its workers, how many it wants, its grouped imports and their members, and its goods' rules. */
    public record Staff(int wanted, List<StaffView.Worker> workers, List<StaffView.Group> groups,
                        FarmViewPayload.Sharing sharing) {
        public static final StreamCodec<ByteBuf, Staff> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Staff::wanted,
                StaffView.Worker.STREAM_CODEC.apply(ByteBufCodecs.list()), Staff::workers,
                StaffView.Group.STREAM_CODEC.apply(ByteBufCodecs.list()), Staff::groups,
                FarmViewPayload.Sharing.STREAM_CODEC, Staff::sharing,
                Staff::new);
    }

    /** Machines, power into the room (W), its bearings ("x y z|W"), and its problems worst first (Flow's codes). */
    public record Header(int machines, float powerIn, List<String> bearings, List<String> problems) {
        public static final StreamCodec<ByteBuf, Header> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Header::machines,
                ByteBufCodecs.FLOAT, Header::powerIn,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Header::bearings,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Header::problems,
                Header::new);
    }

    /**
     * kind: in, group, out or box (a container; nums: how many items it holds). label: the item, or the block id. recipe: its id ("" for
     * none). nums: for a group count, capacity, running, power (W), by hand, by shaft, by heat,
     * running measured (-1: none); for an import its rate, 1 if it's to be had (0 not), its plan
     * (-1: none) and measured (-1: none); for an export its rate, 1, -1, measured.
     */
    public record Node(String id, String kind, String label, String recipe, String output, List<Float> nums) {
        public static final StreamCodec<ByteBuf, Node> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Node::id,
                ByteBufCodecs.STRING_UTF8, Node::kind,
                ByteBufCodecs.STRING_UTF8, Node::label,
                ByteBufCodecs.STRING_UTF8, Node::recipe,
                ByteBufCodecs.STRING_UTF8, Node::output,
                ByteBufCodecs.FLOAT.apply(ByteBufCodecs.list()), Node::nums,
                Node::new);

        public float num(int i) {
            return i < nums.size() ? nums.get(i) : 0;
        }
    }

    /** rate: in theory (-1: none, a line to or from a container); actual: measured over the last game hour (-1: nothing measured yet). */
    public record Link(String from, String to, String item, float rate, int state, float actual) {
        public static final StreamCodec<ByteBuf, Link> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Link::from,
                ByteBufCodecs.STRING_UTF8, Link::to,
                ByteBufCodecs.STRING_UTF8, Link::item,
                ByteBufCodecs.FLOAT, Link::rate,
                ByteBufCodecs.VAR_INT, Link::state,
                ByteBufCodecs.FLOAT, Link::actual,
                Link::new);
    }

    public record Where(BlockPos pos, String name, String settlement) {
        public static final StreamCodec<ByteBuf, Where> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Where::pos,
                ByteBufCodecs.STRING_UTF8, Where::name,
                ByteBufCodecs.STRING_UTF8, Where::settlement,
                Where::new);
    }

    public static final Type<WorkshopViewPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "workshop_view"));

    public static final StreamCodec<ByteBuf, WorkshopViewPayload> STREAM_CODEC = StreamCodec.composite(
            Where.STREAM_CODEC, p -> new Where(p.pos(), p.name(), p.settlement()),
            Header.STREAM_CODEC, WorkshopViewPayload::header,
            Node.STREAM_CODEC.apply(ByteBufCodecs.list()), WorkshopViewPayload::nodes,
            Link.STREAM_CODEC.apply(ByteBufCodecs.list()), WorkshopViewPayload::links,
            Staff.STREAM_CODEC, WorkshopViewPayload::staff,
            Lines.STREAM_CODEC, WorkshopViewPayload::lines,
            (w, h, n, l, st, ls) -> new WorkshopViewPayload(w.pos(), w.name(), w.settlement(), h, n, l, st, ls));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
