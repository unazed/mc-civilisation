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
 * Server to client: open a mine's screen. problem is a translation key ("" if it can be worked);
 * rows are the minerals the colony's survey of the chunk found (none before it's been surveyed);
 * staff's wanted is the crew its target takes.
 */
public record MineViewPayload(BlockPos pos, FarmViewPayload.Place place, Problem problem, Plan plan, Body body,
                              FarmViewPayload.Sharing sharing) implements CustomPacketPayload {

    /** Why it can't be worked (a lang key, "" if it can), and where its shaft is blocked. */
    public record Problem(String key, int blockedAt) {
        public static final StreamCodec<ByteBuf, Problem> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Problem::key,
                ByteBufCodecs.VAR_INT, Problem::blockedAt,
                Problem::new);
    }

    /** The target: units a day, whether the chief set it, what one novice's day brings up here, and the crew it takes. */
    public record Target(double units, boolean set, double one, int crew) {
        public static final StreamCodec<ByteBuf, Target> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, Target::units,
                ByteBufCodecs.BOOL, Target::set,
                ByteBufCodecs.DOUBLE, Target::one,
                ByteBufCodecs.VAR_INT, Target::crew,
                Target::new);
    }

    /** Its chunk, how long ago (ticks) the colony surveyed it (-1: never), its target, and whether its mix is the chief's own. */
    public record Plan(int x, int z, long surveyAge, Target target, boolean own) {
        public static final StreamCodec<ByteBuf, Plan> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Plan::x,
                ByteBufCodecs.VAR_INT, Plan::z,
                ByteBufCodecs.VAR_LONG, Plan::surveyAge,
                Target.STREAM_CODEC, Plan::target,
                ByteBufCodecs.BOOL, Plan::own,
                Plan::new);
    }

    /**
     * A mineral: how far the colony reads its name (0..1, -1 not at all), the survey's reading,
     * its share in percent, what the crew brings up a day, and its part of the target.
     */
    public record Row(String id, double read, String reading, int percent, double perDay, double ofTarget) {
        public static final StreamCodec<ByteBuf, Row> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Row::id,
                ByteBufCodecs.DOUBLE, Row::read,
                ByteBufCodecs.STRING_UTF8, Row::reading,
                ByteBufCodecs.VAR_INT, Row::percent,
                ByteBufCodecs.DOUBLE, Row::perDay,
                ByteBufCodecs.DOUBLE, Row::ofTarget,
                Row::new);
    }

    public record Body(List<Row> rows, BakehouseViewPayload.Staff staff) {
        public static final StreamCodec<ByteBuf, Body> STREAM_CODEC = StreamCodec.composite(
                Row.STREAM_CODEC.apply(ByteBufCodecs.list()), Body::rows,
                BakehouseViewPayload.Staff.STREAM_CODEC, Body::staff,
                Body::new);
    }

    public MineViewPayload(BlockPos pos, FarmViewPayload.Place place, String problem, int blockedAt, Plan plan, List<Row> rows,
                           BakehouseViewPayload.Staff staff, FarmViewPayload.Sharing sharing) {
        this(pos, place, new Problem(problem, blockedAt), plan, new Body(rows, staff), sharing);
    }

    public String settlement() {
        return place.settlement();
    }

    public String name() {
        return place.name();
    }

    public static final Type<MineViewPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "mine_view"));

    public static final StreamCodec<ByteBuf, MineViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, MineViewPayload::pos,
            FarmViewPayload.Place.STREAM_CODEC, MineViewPayload::place,
            Problem.STREAM_CODEC, MineViewPayload::problem,
            Plan.STREAM_CODEC, MineViewPayload::plan,
            Body.STREAM_CODEC, MineViewPayload::body,
            FarmViewPayload.Sharing.STREAM_CODEC, MineViewPayload::sharing,
            MineViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
