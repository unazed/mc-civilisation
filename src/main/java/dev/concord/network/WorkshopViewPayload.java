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
 * Server to client: a workshop's screen. Its flow in theory (sim/process/Flow): nodes are machine
 * groups ("group") and containers ("box"); links carry an item between them, in a state (Flow.State's
 * ordinal). What comes in from the stockpiles and goes out to them is in each one's goods.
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
     * A thing a group or container takes or gives, as a row of the side panel (settlement/WorkshopLines): the
     * places it comes from or goes to (IMPORTS, EXPORT, or a node's id), those that do so only by being open
     * to anything, and all it could be set to (none: nothing to pick). nums: for a made thing its stock, how
     * many to keep (-1: no limit) and 1 if that's enough; for a liquid the litres in the tanks.
     */
    public record Good(String item, List<String> places, List<String> open, List<String> options, int state, List<Float> nums) {
        public static final String IMPORTS = "in", EXPORT = "out", FLUID = "fluid:";
        /** SHORT: less than it wants; NONE: none to be had; NOWHERE: it comes from, or goes, nowhere. */
        public static final int FINE = 0, SHORT = 1, NONE = 2, NOWHERE = 3;

        public static final StreamCodec<ByteBuf, Good> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Good::item,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Good::places,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Good::open,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Good::options,
                ByteBufCodecs.VAR_INT, Good::state,
                ByteBufCodecs.FLOAT.apply(ByteBufCodecs.list()), Good::nums,
                Good::new);

        public float num(int i) {
            return i < nums.size() ? nums.get(i) : 0;
        }
    }

    /**
     * A group as the chief changes it: the items it takes and makes, the recipes its machines could
     * run ("id|in,in|out,out"), the one picked for all of them ("" for none: inferred), and each machine.
     */
    public record Choice(String id, List<Good> takes, List<Good> makes, List<String> options, String pinned, List<Each> machines) {
        public static final StreamCodec<ByteBuf, Choice> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Choice::id,
                Good.STREAM_CODEC.apply(ByteBufCodecs.list()), Choice::takes,
                Good.STREAM_CODEC.apply(ByteBufCodecs.list()), Choice::makes,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Choice::options,
                ByteBufCodecs.STRING_UTF8, Choice::pinned,
                Each.STREAM_CODEC.apply(ByteBufCodecs.list()), Choice::machines,
                Choice::new);
    }

    /** One of its containers: its number among those of its block (0: the only one), the name given it ("" for none), what's in it, most first, and what it's set to take and where what's in it goes. */
    public record Box(BlockPos pos, int number, String name, List<FarmViewPayload.Held> holds, List<Good> takes, List<Good> gives) {
        public static final StreamCodec<ByteBuf, Box> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Box::pos,
                ByteBufCodecs.VAR_INT, Box::number,
                ByteBufCodecs.STRING_UTF8, Box::name,
                FarmViewPayload.Held.STREAM_CODEC.apply(ByteBufCodecs.list()), Box::holds,
                Good.STREAM_CODEC.apply(ByteBufCodecs.list()), Box::takes,
                Good.STREAM_CODEC.apply(ByteBufCodecs.list()), Box::gives,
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
     * kind: group or box (a container). label: the block id. recipe: its id ("" for none). nums: a group's
     * count, power (W), and how many are worked by hand, by shaft, by heat; how many items a container holds.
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

    /** A line carrying an item, in a state (Flow.State's ordinal). */
    public record Link(String from, String to, String item, int state) {
        public static final StreamCodec<ByteBuf, Link> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Link::from,
                ByteBufCodecs.STRING_UTF8, Link::to,
                ByteBufCodecs.STRING_UTF8, Link::item,
                ByteBufCodecs.VAR_INT, Link::state,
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
