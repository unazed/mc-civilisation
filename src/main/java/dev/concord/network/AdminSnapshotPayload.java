package dev.concord.network;

import dev.concord.Concord;
import dev.concord.ConcordConfig;
import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.settlement.Meals;
import dev.concord.settlement.Homes;
import dev.concord.sim.Loyalty;
import dev.concord.sim.Policies;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Server to client: everything the administration menu shows. Grows as systems are added. */
public record AdminSnapshotPayload(boolean hasColony, String colonyName, List<SettlementView> settlements, int mealsPerDay,
                                   ResearchView research)
        implements CustomPacketPayload {

    /** A tech's progress in points, its cost, its share of each day's points, and what that comes to a day. */
    public record Progress(double done, double cost, int share, double perDay) {
        public static final StreamCodec<ByteBuf, Progress> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, Progress::done,
                ByteBufCodecs.DOUBLE, Progress::cost,
                ByteBufCodecs.VAR_INT, Progress::share,
                ByteBufCodecs.DOUBLE, Progress::perDay,
                Progress::new);
    }

    /** A tech's samples: switched on, already taken, what they are, and whether the stockpiles have them. */
    public record Samples(boolean use, boolean taken, String text, boolean available) {
        public static final StreamCodec<ByteBuf, Samples> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, Samples::use,
                ByteBufCodecs.BOOL, Samples::taken,
                ByteBufCodecs.STRING_UTF8, Samples::text,
                ByteBufCodecs.BOOL, Samples::available,
                Samples::new);
    }

    /** state: 0 researched, 1 available, 2 locked (requires is a comma-separated list of tech ids). */
    public record TechView(String id, int state, String requires, Progress progress, Samples samples) {
        public static final StreamCodec<ByteBuf, TechView> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, TechView::id,
                ByteBufCodecs.VAR_INT, TechView::state,
                ByteBufCodecs.STRING_UTF8, TechView::requires,
                Progress.STREAM_CODEC, TechView::progress,
                Samples.STREAM_CODEC, TechView::samples,
                TechView::new);
    }

    /**
     * The colony's research: every tech, points per day, the unspent pool, desks, and where the
     * points come from: the base rate, then one "name|skill|points a day" per scholar.
     */
    public record ResearchView(List<TechView> techs, double perDay, double pool, int desks, double base, List<String> scholars) {
        public static final ResearchView EMPTY = new ResearchView(List.of(), 0, 0, 0, 0, List.of());
        public static final StreamCodec<ByteBuf, ResearchView> STREAM_CODEC = StreamCodec.composite(
                TechView.STREAM_CODEC.apply(ByteBufCodecs.list()), ResearchView::techs,
                ByteBufCodecs.DOUBLE, ResearchView::perDay,
                ByteBufCodecs.DOUBLE, ResearchView::pool,
                ByteBufCodecs.VAR_INT, ResearchView::desks,
                ByteBufCodecs.DOUBLE, ResearchView::base,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), ResearchView::scholars,
                ResearchView::new);
    }

    /** Where a settlement is and its state. */
    public record Summary(UUID id, String name, BlockPos townHall, boolean capital, int chunks, boolean enclosed) {
        public static final StreamCodec<ByteBuf, Summary> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Summary::id,
                ByteBufCodecs.STRING_UTF8, Summary::name,
                BlockPos.STREAM_CODEC, Summary::townHall,
                ByteBufCodecs.BOOL, Summary::capital,
                ByteBufCodecs.VAR_INT, Summary::chunks,
                ByteBufCodecs.BOOL, Summary::enclosed,
                Summary::new);
    }

    /** One villager as the menu shows it. food and housing are loyalty factors, 0..1. */
    /**
     * Whether a villager has a body, and if it's stranded, where and for how many more seconds
     * (else -1); job is where they work ("" if unemployed).
     */
    public record Body(boolean embodied, BlockPos strandedAt, int strandedSeconds, String job) {
        public static final StreamCodec<ByteBuf, Body> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, Body::embodied,
                BlockPos.STREAM_CODEC, Body::strandedAt,
                ByteBufCodecs.VAR_INT, Body::strandedSeconds,
                ByteBufCodecs.STRING_UTF8, Body::job,
                Body::new);

        public double work() {
            return job.isEmpty() ? 0 : 1;
        }

        public boolean stranded() {
            return strandedSeconds >= 0;
        }
    }

    public record VillagerView(String name, double food, double housing, long tenureTicks, Body body,
                               List<Double> meals) {
        public static final StreamCodec<ByteBuf, VillagerView> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, VillagerView::name,
                ByteBufCodecs.DOUBLE, VillagerView::food,
                ByteBufCodecs.DOUBLE, VillagerView::housing,
                ByteBufCodecs.VAR_LONG, VillagerView::tenureTicks,
                Body.STREAM_CODEC, VillagerView::body,
                ByteBufCodecs.DOUBLE.apply(ByteBufCodecs.list()), VillagerView::meals,
                VillagerView::new);

        public double loyalty() {
            return Loyalty.score(food, housing, body.work());
        }
    }

    /** Beds in a settlement: in Houses, makeshift (elsewhere), and House beds over what their floor allows. */
    public record Beds(int proper, int makeshift, int overcrowded) {
        public static final StreamCodec<ByteBuf, Beds> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Beds::proper,
                ByteBufCodecs.VAR_INT, Beds::makeshift,
                ByteBufCodecs.VAR_INT, Beds::overcrowded,
                Beds::new);

        public int total() {
            return proper + makeshift;
        }
    }

    /**
     * A settlement in the menu. food is in meals (stored food plus leftovers); policies are
     * "id=option" for every policy, in Policies.ALL order; stockpiles counts working ones.
     */
    public record SettlementView(Summary summary, Beds beds, double food, int stockpiles, List<String> policies,
                                 List<VillagerView> villagers) {
        public static final StreamCodec<ByteBuf, SettlementView> STREAM_CODEC = StreamCodec.composite(
                Summary.STREAM_CODEC, SettlementView::summary,
                Beds.STREAM_CODEC, SettlementView::beds,
                ByteBufCodecs.DOUBLE, SettlementView::food,
                ByteBufCodecs.VAR_INT, SettlementView::stockpiles,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), SettlementView::policies,
                VillagerView.STREAM_CODEC.apply(ByteBufCodecs.list()), SettlementView::villagers,
                SettlementView::new);

        public String policy(String id) {
            for (String p : policies) {
                int eq = p.indexOf('=');
                if (eq > 0 && p.substring(0, eq).equals(id)) return p.substring(eq + 1);
            }
            return "";
        }

        public double averageLoyalty() {
            if (villagers.isEmpty()) return 0;
            double sum = 0;
            for (VillagerView v : villagers) sum += v.loyalty();
            return sum / villagers.size();
        }
    }

    public static final Type<AdminSnapshotPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "admin_snapshot"));

    public static final StreamCodec<ByteBuf, AdminSnapshotPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, AdminSnapshotPayload::hasColony,
            ByteBufCodecs.STRING_UTF8, AdminSnapshotPayload::colonyName,
            SettlementView.STREAM_CODEC.apply(ByteBufCodecs.list()), AdminSnapshotPayload::settlements,
            ByteBufCodecs.VAR_INT, AdminSnapshotPayload::mealsPerDay,
            ResearchView.STREAM_CODEC, AdminSnapshotPayload::research,
            AdminSnapshotPayload::new);

    public static AdminSnapshotPayload forPlayer(ServerPlayer player) {
        ConcordData data = ConcordData.get(player.server);
        int perDay = Math.max(1, 24000 / ConcordConfig.MEAL_INTERVAL.get());
        Colony colony = data.colonyOf(player.getUUID()).orElse(null);
        if (colony == null) {
            return new AdminSnapshotPayload(false, "", List.of(), perDay, ResearchView.EMPTY);
        }
        List<SettlementView> list = new ArrayList<>();
        for (Settlement s : data.settlementsOf(colony)) {
            ServerLevel level = player.server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(s.dimension())));
            boolean loaded = level != null && level.isLoaded(s.townHall());
            Homes.Result homes = loaded ? Homes.compute(level, data, s) : null;
            Beds beds = homes == null ? new Beds(0, 0, 0) : new Beds(homes.proper(), homes.makeshift(), homes.overcrowded());
            double food = (loaded ? Meals.foodPoints(level, data, s) : s.foodBalance()) / ConcordConfig.MEAL_POINTS.get();
            int stockpiles = loaded ? Meals.stockpiles(level, data, s).size() : 0;
            List<String> policies = new ArrayList<>();
            for (Policies.Policy p : Policies.ALL) {
                policies.add(p.id() + "=" + Policies.get(s.policies(), p));
            }
            List<VillagerView> villagers = new ArrayList<>();
            List<VillagerRecord> records = data.villagersOf(s);
            long now = level == null ? 0 : level.getGameTime();
            for (int i = 0; i < records.size(); i++) {
                VillagerRecord v = records.get(i);
                List<Double> meals = new ArrayList<>();
                for (double m : v.meals()) meals.add(m);
                villagers.add(new VillagerView(v.name(), Loyalty.foodFactor(v.meals()), homes == null ? 0 : homes.housing(v.id()),
                        Math.max(0, now - v.arrivedGameTime()), body(level, v, now), meals));
            }
            Summary summary = new Summary(s.id(), s.name(), s.townHall(), s.capital(), s.chunkCount(), s.enclosed());
            list.add(new SettlementView(summary, beds, food, stockpiles, policies, villagers));
        }
        return new AdminSnapshotPayload(true, colony.name(), list, perDay,
                dev.concord.settlement.Research.view(player.server, data, colony));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static Body body(ServerLevel level, VillagerRecord v, long now) {
        var st = dev.concord.settlement.Stranded.state(v.id());
        String job = "";
        if (v.workplace() != null) {
            BlockPos w = v.workplace();
            boolean desk = level != null && dev.concord.settlement.Research.isDesk(level, w);
            String where = (desk ? "Study Desk " : "Farm ") + w.getX() + " " + w.getY() + " " + w.getZ();
            job = desk ? where + " · " + dev.concord.sim.Techs.skill(v.worked(dev.concord.settlement.Research.SCHOLAR)).name().toLowerCase() : where;
        }
        final String label = job;
        return st.map(x -> new Body(true, x.at(), (int) (dev.concord.settlement.Stranded.ticksLeft(x, now) / 20), label))
                .orElse(new Body(v.entity() != null, BlockPos.ZERO, -1, label));
    }
}
