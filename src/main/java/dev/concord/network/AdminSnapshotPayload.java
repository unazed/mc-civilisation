package dev.concord.network;

import dev.concord.Concord;
import dev.concord.ConcordConfig;
import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.settlement.Meals;
import dev.concord.settlement.Homes;
import dev.concord.sim.AdminPages;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server to client: what the administration menu shows. Every settlement comes in brief; the costly
 * sections (sim/AdminPages) only for the settlement whose page the player has open, which the client
 * reports (AdminPagePayload, RequestAdminPayload) and the server remembers per player.
 */
public record AdminSnapshotPayload(boolean hasColony, ColonyView colony, List<SettlementView> settlements, Basis basis,
                                   ResearchView research, TimetablesView timetables)
        implements CustomPacketPayload {

    /** Meals a day per villager by the clock, and the admin page this snapshot was built for. */
    public record Basis(int mealsPerDay, String page) {
        public static final StreamCodec<ByteBuf, Basis> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Basis::mealsPerDay,
                ByteBufCodecs.STRING_UTF8, Basis::page,
                Basis::new);
    }

    public int mealsPerDay() {
        return basis.mealsPerDay();
    }

    /** The admin page this was built for: what it holds beyond the brief (sim/AdminPages). */
    public String page() {
        return basis.page();
    }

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

    /** Where the research points come from: desks, the base rate, then one "name|skill|points a day" per scholar. */
    public record Sources(int desks, double base, List<String> scholars) {
        public static final StreamCodec<ByteBuf, Sources> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Sources::desks,
                ByteBufCodecs.DOUBLE, Sources::base,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Sources::scholars,
                Sources::new);
    }

    /** A mineral: the points put into reading it (under 0: not come across yet; sim.mining.Lore.COST reads it all) and its families' ids. */
    public record MineralView(String id, double done, List<String> families) {
        public static final StreamCodec<ByteBuf, MineralView> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, MineralView::id,
                ByteBufCodecs.DOUBLE, MineralView::done,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), MineralView::families,
                MineralView::new);
    }

    /**
     * The colony's research: every tech, points per day, the unspent pool, where the points come
     * from, and (once Mining is researched) every mineral.
     */
    public record ResearchView(List<TechView> techs, double perDay, double pool, Sources sources, List<MineralView> minerals) {
        public static final ResearchView EMPTY = new ResearchView(List.of(), 0, 0, new Sources(0, 0, List.of()), List.of());
        public static final StreamCodec<ByteBuf, ResearchView> STREAM_CODEC = StreamCodec.composite(
                TechView.STREAM_CODEC.apply(ByteBufCodecs.list()), ResearchView::techs,
                ByteBufCodecs.DOUBLE, ResearchView::perDay,
                ByteBufCodecs.DOUBLE, ResearchView::pool,
                Sources.STREAM_CODEC, ResearchView::sources,
                MineralView.STREAM_CODEC.apply(ByteBufCodecs.list()), ResearchView::minerals,
                ResearchView::new);

        public int desks() {
            return sources.desks();
        }

        public double base() {
            return sources.base();
        }

        public List<String> scholars() {
            return sources.scholars();
        }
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

    /**
     * Whether a villager has a body, and if it's stranded, where and for how many more seconds
     * (else -1); job is where they work ("" if unemployed), workplace its position, pinned whether
     * they're kept there by hand.
     */
    public record Body(boolean embodied, BlockPos strandedAt, int strandedSeconds, String job, BlockPos workplace,
                       boolean pinned) {
        public static final StreamCodec<ByteBuf, Body> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, Body::embodied,
                BlockPos.STREAM_CODEC, Body::strandedAt,
                ByteBufCodecs.VAR_INT, Body::strandedSeconds,
                ByteBufCodecs.STRING_UTF8, Body::job,
                BlockPos.STREAM_CODEC, Body::workplace,
                ByteBufCodecs.BOOL, Body::pinned,
                Body::new);

        public boolean stranded() {
            return strandedSeconds >= 0;
        }
    }

    /** What's theirs: the coins in their purse, the days of food those would buy, and the days of food they have at home. */
    public record Holdings(int purse, double savings, double pantry) {
        public static final StreamCodec<ByteBuf, Holdings> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Holdings::purse,
                ByteBufCodecs.DOUBLE, Holdings::savings,
                ByteBufCodecs.DOUBLE, Holdings::pantry,
                Holdings::new);
    }

    /** Finances: the factor, recent paydays against the going wage, and the last payday in labour-hours (going wage, meals' share, basket); and what's theirs. */
    public record PayView(double factor, double recent, double going, double meals, double basket, Holdings holdings) {
        public int purse() {
            return holdings.purse();
        }

        public double pantry() {
            return holdings.pantry();
        }

        public static final StreamCodec<ByteBuf, PayView> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, PayView::factor,
                ByteBufCodecs.DOUBLE, PayView::recent,
                ByteBufCodecs.DOUBLE, PayView::going,
                ByteBufCodecs.DOUBLE, PayView::meals,
                ByteBufCodecs.DOUBLE, PayView::basket,
                Holdings.STREAM_CODEC, PayView::holdings,
                PayView::new);
    }

    /** Where a villager sleeps: the bed's head (ZERO: none) and its quality (0 none), and whether it's in a House (else makeshift). */
    public record Home(BlockPos bed, double quality, boolean house) {
        public static final StreamCodec<ByteBuf, Home> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Home::bed,
                ByteBufCodecs.DOUBLE, Home::quality,
                ByteBufCodecs.BOOL, Home::house,
                Home::new);

        public boolean has() {
            return quality > 0;
        }
    }

    /** Loyalty factors (0..1, food and pay can pass 1), time served, recent meals (each 0..1) and their bed. */
    /** A villager's needs as loyalty counts them, each 0 to 1 (food up to its cap): fed, housed, watered. */
    public record Needs(double food, double housing, double water) {
        public static final StreamCodec<ByteBuf, Needs> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, Needs::food,
                ByteBufCodecs.DOUBLE, Needs::housing,
                ByteBufCodecs.DOUBLE, Needs::water,
                Needs::new);
    }

    public record Factors(Needs needs, long tenureTicks, PayView pay, List<Double> meals, Home home) {
        public double food() {
            return needs.food();
        }

        public double housing() {
            return needs.housing();
        }

        public double water() {
            return needs.water();
        }

        public static final StreamCodec<ByteBuf, Factors> STREAM_CODEC = StreamCodec.composite(
                Needs.STREAM_CODEC, Factors::needs,
                ByteBufCodecs.VAR_LONG, Factors::tenureTicks,
                PayView.STREAM_CODEC, Factors::pay,
                ByteBufCodecs.DOUBLE.apply(ByteBufCodecs.list()), Factors::meals,
                Home.STREAM_CODEC, Factors::home,
                Factors::new);
    }

    /**
     * Today's walking: legs in blocks (home to the Hall, the Hall to work, work to the Hall, work to
     * the stockpile; -1 for none), the day's multiplier, ticks inside work and outside it, their
     * shift's ticks, the meal walk's overrun past the hour (ticks), and how walks run here (mean, spread).
     */
    public record WalkView(List<Double> legs, double multiplier, double inWork, double outside, double shift, List<Double> extra) {
        public static final StreamCodec<ByteBuf, WalkView> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE.apply(ByteBufCodecs.list()), WalkView::legs,
                ByteBufCodecs.DOUBLE, WalkView::multiplier,
                ByteBufCodecs.DOUBLE, WalkView::inWork,
                ByteBufCodecs.DOUBLE, WalkView::outside,
                ByteBufCodecs.DOUBLE, WalkView::shift,
                ByteBufCodecs.DOUBLE.apply(ByteBufCodecs.list()), WalkView::extra,
                WalkView::new);

        public double overrun() {
            return extra.get(0);
        }

        public double mean() {
            return extra.get(1);
        }

        public double sd() {
            return extra.get(2);
        }
    }

    /**
     * Ticks worked at each work they've any skill in (Works.ALL's first, in its order, then machines' own by id; never carrying), for a farmer their patch and
     * load as the Farm screen shows them, for a miner or a workshop worker theirs as their structure's screen does, today's
     * walking, and what they're doing now (Villagers.doing: "working", "asleep", "off_duty", "day_off", "idle", "stranded", "away").
     */
    public record Skill(String work, long ticks) {
        public static final StreamCodec<ByteBuf, Skill> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Skill::work, ByteBufCodecs.VAR_LONG, Skill::ticks, Skill::new);
    }

    public record Work(List<Skill> worked, java.util.Optional<FarmViewPayload.Worker> farm,
                       java.util.Optional<StaffView.Worker> job, java.util.Optional<WalkView> walk, String status) {
        public static final StreamCodec<ByteBuf, Work> STREAM_CODEC = StreamCodec.composite(
                Skill.STREAM_CODEC.apply(ByteBufCodecs.list()), Work::worked,
                ByteBufCodecs.optional(FarmViewPayload.Worker.STREAM_CODEC), Work::farm,
                ByteBufCodecs.optional(StaffView.Worker.STREAM_CODEC), Work::job,
                ByteBufCodecs.optional(WalkView.STREAM_CODEC), Work::walk,
                ByteBufCodecs.STRING_UTF8, Work::status,
                Work::new);
    }

    /** What wears on a villager: days strained, and the share of their work hours in the night's antisocial hours. */
    public record Strain(int days, double night) {
        public static final StreamCodec<ByteBuf, Strain> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Strain::days,
                ByteBufCodecs.DOUBLE, Strain::night,
                Strain::new);
    }

    /**
     * Work and output: loyalty's work factor (0..1), productivity's loyalty and fatigue parts,
     * fatigue carried, what strains them, hours worked so far today.
     */
    public record Output(double work, double loyaltyPart, double fatiguePart, double fatigue, Strain strain, double hoursToday) {
        public static final StreamCodec<ByteBuf, Output> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, Output::work,
                ByteBufCodecs.DOUBLE, Output::loyaltyPart,
                ByteBufCodecs.DOUBLE, Output::fatiguePart,
                ByteBufCodecs.DOUBLE, Output::fatigue,
                Strain.STREAM_CODEC, Output::strain,
                ByteBufCodecs.DOUBLE, Output::hoursToday,
                Output::new);

        public int strainDays() {
            return strain.days();
        }

        public double productivity() {
            return loyaltyPart * fatiguePart;
        }
    }

    /** A parent: their id (who may since have died) and name. */
    public record Parent(UUID id, String name) {
        public static final StreamCodec<ByteBuf, Parent> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Parent::id,
                ByteBufCodecs.STRING_UTF8, Parent::name,
                Parent::new);
    }

    /**
     * Age and family: their age and lifespan in ticks (lifespan 0: not set yet), their parents
     * (none: they arrived), their children's ids, and whether their rest is coming of age (rather
     * than after a birth).
     */
    public record Kin(long age, long lifespan, List<Parent> parents, List<UUID> children, boolean maturing) {
        public static final StreamCodec<ByteBuf, Kin> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, Kin::age,
                ByteBufCodecs.VAR_LONG, Kin::lifespan,
                Parent.STREAM_CODEC.apply(ByteBufCodecs.list()), Kin::parents,
                UUIDUtil.STREAM_CODEC.apply(ByteBufCodecs.list()), Kin::children,
                ByteBufCodecs.BOOL, Kin::maturing,
                Kin::new);
    }

    /**
     * Who a villager is: name, traits (0..1), ticks until their child is due (-1: not expecting),
     * ticks until they can check for one (-1: not resting), and family.
     */
    public record Who(String name, double foresight, double optimism, long dueIn, long restIn, Kin kin) {
        public static final StreamCodec<ByteBuf, Who> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Who::name,
                ByteBufCodecs.DOUBLE, Who::foresight,
                ByteBufCodecs.DOUBLE, Who::optimism,
                ByteBufCodecs.VAR_LONG, Who::dueIn,
                ByteBufCodecs.VAR_LONG, Who::restIn,
                Kin.STREAM_CODEC, Who::kin,
                Who::new);

        public boolean expecting() {
            return dueIn >= 0;
        }

        public boolean resting() {
            return restIn >= 0;
        }
    }

    /** One villager as the menu shows it. */
    public record VillagerView(UUID id, Who who, Factors factors, Body body, Work work, Output output) {
        public static final StreamCodec<ByteBuf, VillagerView> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, VillagerView::id,
                Who.STREAM_CODEC, VillagerView::who,
                Factors.STREAM_CODEC, VillagerView::factors,
                Body.STREAM_CODEC, VillagerView::body,
                Work.STREAM_CODEC, VillagerView::work,
                Output.STREAM_CODEC, VillagerView::output,
                VillagerView::new);

        public String name() {
            return who.name();
        }

        public List<Double> meals() {
            return factors.meals();
        }

        public double food() {
            return factors.food();
        }

        public double housing() {
            return factors.housing();
        }

        public long tenureTicks() {
            return factors.tenureTicks();
        }

        public double finances() {
            return factors.pay().factor();
        }

        public double water() {
            return factors.water();
        }

        public Loyalty.Factors loyaltyFactors() {
            return new Loyalty.Factors(food(), housing(), finances(), output.work(), water());
        }

        public double loyalty() {
            return loyaltyFactors().score();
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

    /** A wage basket line: item id, count a day, whether the profession wants it, and what one is worth to them (labour-hours). */
    /** auto: coins worked out each payday (count: what they'd come to now, a worker); autoCount: the same, whatever's set. */
    public record LineView(String item, int count, boolean wanted, double value, boolean auto, int autoCount) {
        public static final StreamCodec<ByteBuf, LineView> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, LineView::item,
                ByteBufCodecs.VAR_INT, LineView::count,
                ByteBufCodecs.BOOL, LineView::wanted,
                ByteBufCodecs.DOUBLE, LineView::value,
                ByteBufCodecs.BOOL, LineView::auto,
                ByteBufCodecs.VAR_INT, LineView::autoCount,
                LineView::new);
    }

    /** A profession's wages: workers, average going wage and offer (labour-hours a day), average pay factor (-1: nobody), and its basket. */
    public record ProfessionView(String profession, int workers, double going, double offered, double pay, List<LineView> basket) {
        public static final StreamCodec<ByteBuf, ProfessionView> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, ProfessionView::profession,
                ByteBufCodecs.VAR_INT, ProfessionView::workers,
                ByteBufCodecs.DOUBLE, ProfessionView::going,
                ByteBufCodecs.DOUBLE, ProfessionView::offered,
                ByteBufCodecs.DOUBLE, ProfessionView::pay,
                LineView.STREAM_CODEC.apply(ByteBufCodecs.list()), ProfessionView::basket,
                ProfessionView::new);
    }

    /** Every profession's wages, the item ids in the stockpiles (what a basket can offer), whether wages can be paid in coin (a line of the coin itself), and who's paid least. */
    public record WagesView(List<ProfessionView> professions, List<String> options, boolean coin, LowestView lowest) {
        public static final WagesView EMPTY = new WagesView(List.of(), List.of(), false, LowestView.NONE);
        public static final StreamCodec<ByteBuf, WagesView> STREAM_CODEC = StreamCodec.composite(
                ProfessionView.STREAM_CODEC.apply(ByteBufCodecs.list()), WagesView::professions,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), WagesView::options,
                ByteBufCodecs.BOOL, WagesView::coin,
                LowestView.STREAM_CODEC, WagesView::lowest,
                WagesView::new);
    }

    /** Whoever the last payday gave the fewest coins (no name: nobody to show), their job, and the coins a day's food costs them (0: it's given; -1: none's sold). */
    public record LowestView(String name, String profession, int coins, int food) {
        public static final LowestView NONE = new LowestView("", "", 0, 0);
        public static final StreamCodec<ByteBuf, LowestView> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, LowestView::name,
                ByteBufCodecs.STRING_UTF8, LowestView::profession,
                ByteBufCodecs.VAR_INT, LowestView::coins,
                ByteBufCodecs.VAR_INT, LowestView::food,
                LowestView::new);
    }

    /** A settlement's coin, once Coinage is researched (on): its name and face, the hours one takes, how many are in the stockpiles and were struck today. */
    public record CurrencyView(boolean on, String name, String face, double made, long treasury, long struck) {
        public static final CurrencyView NONE = new CurrencyView(false, "", dev.concord.sim.coin.CoinFace.BLANK, 0, 0, 0);
        public static final StreamCodec<ByteBuf, CurrencyView> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, CurrencyView::on,
                ByteBufCodecs.STRING_UTF8, CurrencyView::name,
                ByteBufCodecs.STRING_UTF8, CurrencyView::face,
                ByteBufCodecs.DOUBLE, CurrencyView::made,
                ByteBufCodecs.VAR_LONG, CurrencyView::treasury,
                ByteBufCodecs.VAR_LONG, CurrencyView::struck,
                CurrencyView::new);
    }

    /** Births: whether they're on, the streak of day closes with enough food, and the rules' cover and streak. */
    public record BirthsView(boolean enabled, int streak, double coverDays, int streakDays) {
        public static final BirthsView OFF = new BirthsView(false, 0, 0, 0);
        public static final StreamCodec<ByteBuf, BirthsView> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, BirthsView::enabled,
                ByteBufCodecs.VAR_INT, BirthsView::streak,
                ByteBufCodecs.DOUBLE, BirthsView::coverDays,
                ByteBufCodecs.VAR_INT, BirthsView::streakDays,
                BirthsView::new);
    }

    /** Beds, food in servings (stored food at its portions plus leftovers), working stockpiles, meals needed a day, wages, births. */
    /** What a settlement has to eat and drink: meals in store, stockpiles, meals needed a day, fresh water at the Hall (L; under nought: no tank there). */
    public record Larder(double food, int stockpiles, double need, double water) {
        public static final StreamCodec<ByteBuf, Larder> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, Larder::food,
                ByteBufCodecs.VAR_INT, Larder::stockpiles,
                ByteBufCodecs.DOUBLE, Larder::need,
                ByteBufCodecs.DOUBLE, Larder::water,
                Larder::new);
    }

    public record Stats(Beds beds, Larder larder, WagesView wages, BirthsView births, CurrencyView currency) {
        public double food() {
            return larder.food();
        }

        public int stockpiles() {
            return larder.stockpiles();
        }

        public double need() {
            return larder.need();
        }

        public double water() {
            return larder.water();
        }

        public static final StreamCodec<ByteBuf, Stats> STREAM_CODEC = StreamCodec.composite(
                Beds.STREAM_CODEC, Stats::beds,
                Larder.STREAM_CODEC, Stats::larder,
                WagesView.STREAM_CODEC, Stats::wages,
                BirthsView.STREAM_CODEC, Stats::births,
                CurrencyView.STREAM_CODEC, Stats::currency,
                Stats::new);
    }

    /**
     * A workplace: kind is "farm" or "desk"; want is how many it could use before its cap (-1 for
     * none); priority is a signed number (JobAllocation.LOW to HIGH); workers are names, pinned ones first.
     */
    /** Who works a workplace (names, pinned first) and each one's share of a standard day there. */
    public record Staffed(List<String> names, List<Double> days) {
        public static final StreamCodec<ByteBuf, Staffed> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Staffed::names,
                ByteBufCodecs.DOUBLE.apply(ByteBufCodecs.list()), Staffed::days,
                Staffed::new);
    }

    public record WorkplaceView(BlockPos pos, String kind, int want, int cap, int priority, Staffed staffed) {
        public static final StreamCodec<ByteBuf, WorkplaceView> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, WorkplaceView::pos,
                ByteBufCodecs.STRING_UTF8, WorkplaceView::kind,
                ByteBufCodecs.VAR_INT, WorkplaceView::want,
                ByteBufCodecs.VAR_INT, WorkplaceView::cap,
                ByteBufCodecs.VAR_INT, WorkplaceView::priority,
                Staffed.STREAM_CODEC, WorkplaceView::staffed,
                WorkplaceView::new);

        /** How many it's allowed: want after the cap. */
        public int allowed() {
            return cap < 0 ? want : Math.min(want, cap);
        }

        /** Who works here, pinned first. */
        public List<String> workers() {
            return staffed.names();
        }

        /** Worker-days it has: everyone's hours here over a standard day. */
        public double days() {
            double d = 0;
            for (double x : staffed.days()) d += x;
            return d;
        }

        /** Whole workers it's short of, as job allocation counts them (a part day left over counts as one). */
        public int missing() {
            return dev.concord.sim.ShiftAllocation.openings(allowed(), days(), 1);
        }
    }

    /** A structure: block is its description id, status a short line, ok whether it's working. */
    public record BuildingView(String block, BlockPos pos, String status, boolean ok, String name) {
        public static final StreamCodec<ByteBuf, BuildingView> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, BuildingView::block,
                BlockPos.STREAM_CODEC, BuildingView::pos,
                ByteBufCodecs.STRING_UTF8, BuildingView::status,
                ByteBufCodecs.BOOL, BuildingView::ok,
                ByteBufCodecs.STRING_UTF8, BuildingView::name,
                BuildingView::new);
    }

    /**
     * Goods going from one structure to another: carried by workers (blocks is the path's length,
     * NaN if unknown) or drawn in place. goods: the only goods a drawn link provides, or empty for
     * everything the structure wants. lines: what goes along it, for its tooltip.
     */
    public record LinkView(BlockPos from, BlockPos to, boolean carried, double blocks, List<String> goods, List<LinkLine> lines) {
        public static final StreamCodec<ByteBuf, LinkView> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, LinkView::from,
                BlockPos.STREAM_CODEC, LinkView::to,
                ByteBufCodecs.BOOL, LinkView::carried,
                ByteBufCodecs.DOUBLE, LinkView::blocks,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), LinkView::goods,
                LinkLine.STREAM_CODEC.apply(ByteBufCodecs.list()), LinkView::lines,
                LinkView::new);
    }

    /**
     * One good on a link. Carried: kind is its rule there (MAX, REST, AMOUNT with value a day,
     * SHARE with value a fraction) and count what's gone there today. Drawn: kind is HELD (count
     * the stockpile holds of an import, an item id or Logistics.FUEL / FOOD) or PART (one of the
     * largest items under the FOOD line before it).
     */
    public record LinkLine(String good, String kind, double value, long count) {
        public static final StreamCodec<ByteBuf, LinkLine> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, LinkLine::good,
                ByteBufCodecs.STRING_UTF8, LinkLine::kind,
                ByteBufCodecs.DOUBLE, LinkLine::value,
                ByteBufCodecs.VAR_LONG, LinkLine::count,
                LinkLine::new);
    }

    /**
     * The goods (item ids) a worked structure gives, for choosing which a new link carries; and
     * its imports, for choosing which a new draw gives.
     */
    public record Exports(BlockPos structure, List<String> goods, List<String> imports, List<Offer> offers) {
        public static final StreamCodec<ByteBuf, Exports> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Exports::structure,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Exports::goods,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Exports::imports,
                Offer.STREAM_CODEC.apply(ByteBufCodecs.list()), Exports::offers,
                Exports::new);
    }

    /** Another structure this one could carry straight to, and the goods that could go (its goods the other imports). */
    public record Offer(BlockPos to, List<String> goods) {
        public static final StreamCodec<ByteBuf, Offer> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Offer::to,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Offer::goods,
                Offer::new);
    }

    /**
     * One import of a structure: how much it wants (unit: "items", fuel counted in its longest-burning
     * allowed fuel; or "servings" a day), and the stockpiles or structures that could supply some now.
     */
    public record Want(String good, double amount, String unit, List<BlockPos> from) {
        public static final StreamCodec<ByteBuf, Want> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Want::good,
                ByteBufCodecs.DOUBLE, Want::amount,
                ByteBufCodecs.STRING_UTF8, Want::unit,
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), Want::from,
                Want::new);
    }

    /** One export of a structure, how many have gone out along its links today, and whether it's giving it as it's set now. */
    public record Made(String good, long today, boolean now) {
        public static final StreamCodec<ByteBuf, Made> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Made::good,
                ByteBufCodecs.VAR_LONG, Made::today,
                ByteBufCodecs.BOOL, Made::now,
                Made::new);
    }

    /** A structure's imports and exports, for the logistics page's side panel. */
    public record Node(BlockPos structure, List<Want> imports, List<Made> exports) {
        public static final StreamCodec<ByteBuf, Node> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Node::structure,
                Want.STREAM_CODEC.apply(ByteBufCodecs.list()), Node::imports,
                Made.STREAM_CODEC.apply(ByteBufCodecs.list()), Node::exports,
                Node::new);
    }

    /** Controllers sharing a room (two or more), in the order they're drawn. */
    public record Room(List<BlockPos> members) {
        public static final StreamCodec<ByteBuf, Room> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), Room::members, Room::new);
    }

    /** A settlement's structures and the links between them; editable once Logistics is researched. */
    public record Structures(List<BuildingView> buildings, List<LinkView> links, boolean editable, List<Exports> exports,
                             List<Node> nodes, List<Room> rooms) {
        public static final StreamCodec<ByteBuf, Structures> STREAM_CODEC = StreamCodec.composite(
                BuildingView.STREAM_CODEC.apply(ByteBufCodecs.list()), Structures::buildings,
                LinkView.STREAM_CODEC.apply(ByteBufCodecs.list()), Structures::links,
                ByteBufCodecs.BOOL, Structures::editable,
                Exports.STREAM_CODEC.apply(ByteBufCodecs.list()), Structures::exports,
                Node.STREAM_CODEC.apply(ByteBufCodecs.list()), Structures::nodes,
                Room.STREAM_CODEC.apply(ByteBufCodecs.list()), Structures::rooms,
                Structures::new);
    }

    /** A settlement in the menu. policies are "id=option" for every policy, in Policies.ALL order. */
    public record SettlementView(Summary summary, Stats stats, List<String> policies, List<VillagerView> villagers,
                                 List<WorkplaceView> jobs, Structures structures) {
        public static final StreamCodec<ByteBuf, SettlementView> STREAM_CODEC = StreamCodec.composite(
                Summary.STREAM_CODEC, SettlementView::summary,
                Stats.STREAM_CODEC, SettlementView::stats,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), SettlementView::policies,
                VillagerView.STREAM_CODEC.apply(ByteBufCodecs.list()), SettlementView::villagers,
                WorkplaceView.STREAM_CODEC.apply(ByteBufCodecs.list()), SettlementView::jobs,
                Structures.STREAM_CODEC, SettlementView::structures,
                SettlementView::new);

        public List<BuildingView> buildings() {
            return structures.buildings();
        }

        public List<LinkView> links() {
            return structures.links();
        }

        public Beds beds() {
            return stats.beds();
        }

        public double food() {
            return stats.food();
        }

        public int stockpiles() {
            return stats.stockpiles();
        }

        public int unemployed() {
            return (int) villagers.stream().filter(v -> v.body().job().isEmpty()).count();
        }

        /** Workers the workplaces are allowed but don't have. */
        public int shortBy() {
            int n = 0;
            for (WorkplaceView w : jobs) n += w.missing();
            return n;
        }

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

    /** Something that happened in the colony: the day time then, its kind (lang concord.event.KIND) and its names. */
    public record EventView(long time, String kind, List<String> args) {
        public static final StreamCodec<ByteBuf, EventView> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, EventView::time,
                ByteBufCodecs.STRING_UTF8, EventView::kind,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), EventView::args,
                EventView::new);
    }

    /** A name the chief gave a structure: its controller and the name. */
    public record NameView(BlockPos pos, String name) {
        public static final StreamCodec<ByteBuf, NameView> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, NameView::pos,
                ByteBufCodecs.STRING_UTF8, NameView::name,
                NameView::new);
    }

    /**
     * The colony itself: its name, its latest events (oldest first), and the names given to its
     * settlements' buildings (the ones the Buildings page lists), which every page may show.
     */
    public record ColonyView(String name, List<EventView> events, List<NameView> names) {
        public static final ColonyView NONE = new ColonyView("", List.of(), List.of());
        public static final StreamCodec<ByteBuf, ColonyView> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, ColonyView::name,
                EventView.STREAM_CODEC.apply(ByteBufCodecs.list()), ColonyView::events,
                NameView.STREAM_CODEC.apply(ByteBufCodecs.list()), ColonyView::names,
                ColonyView::new);
    }

    public String colonyName() {
        return colony.name();
    }

    public static final StreamCodec<ByteBuf, AdminSnapshotPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, AdminSnapshotPayload::hasColony,
            ColonyView.STREAM_CODEC, AdminSnapshotPayload::colony,
            SettlementView.STREAM_CODEC.apply(ByteBufCodecs.list()), AdminSnapshotPayload::settlements,
            Basis.STREAM_CODEC, AdminSnapshotPayload::basis,
            ResearchView.STREAM_CODEC, AdminSnapshotPayload::research,
            TimetablesView.STREAM_CODEC, AdminSnapshotPayload::timetables,
            AdminSnapshotPayload::new);

    /** A timetable block: kind, start and end clock hour. */
    public record BlockView(String kind, int start, int end) {
        public static final StreamCodec<ByteBuf, BlockView> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, BlockView::kind,
                ByteBufCodecs.VAR_INT, BlockView::start,
                ByteBufCodecs.VAR_INT, BlockView::end,
                BlockView::new);

        public dev.concord.sim.Timetables.Block block() {
            return new dev.concord.sim.Timetables.Block(kind, start, end);
        }
    }

    /** A sitting: clock hour, and why then ("wake", "midday", "after_work", "evening"). */
    public record MealView(int hour, String kind) {
        public static final StreamCodec<ByteBuf, MealView> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, MealView::hour,
                ByteBufCodecs.STRING_UTF8, MealView::kind,
                MealView::new);
    }

    /** A day of a timetable: its blocks, the sittings it gives, and its meal hour. */
    public record DayView(List<BlockView> blocks, List<MealView> meals, int meal) {
        public static final DayView EMPTY = new DayView(List.of(), List.of(), 12);
        public static final StreamCodec<ByteBuf, DayView> STREAM_CODEC = StreamCodec.composite(
                BlockView.STREAM_CODEC.apply(ByteBufCodecs.list()), DayView::blocks,
                MealView.STREAM_CODEC.apply(ByteBufCodecs.list()), DayView::meals,
                ByteBufCodecs.VAR_INT, DayView::meal,
                DayView::new);

        /** The meal hour as a block, for showing. */
        public BlockView mealBlock() {
            return new BlockView(dev.concord.sim.Timetables.MEAL, meal, meal + 1);
        }

        public int mask() {
            int m = 0;
            for (BlockView b : blocks) m |= b.block().mask();
            return m;
        }
    }

    /** A timetable: name ("" for the standard week, Week.JOBS and a profession for a job's), its seven days, the villagers on it, and whether a job's hours are its own. */
    public record TimetableView(String name, List<DayView> days, List<UUID> members, boolean own) {
        public static final StreamCodec<ByteBuf, TimetableView> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, TimetableView::name,
                DayView.STREAM_CODEC.apply(ByteBufCodecs.list()), TimetableView::days,
                UUIDUtil.STREAM_CODEC.apply(ByteBufCodecs.list()), TimetableView::members,
                ByteBufCodecs.BOOL, TimetableView::own,
                TimetableView::new);

        public DayView day(int day) {
            return days.isEmpty() ? DayView.EMPTY : days.get(Math.floorMod(day, days.size()));
        }
    }

    /**
     * Whether the colony has Timekeeping, the standard week and its jobs' weeks, its timetables, the standard day's
     * length in hours, the hours each profession's workplaces can be worked (masks, in
     * Professions.ALL's order), and the day of the week it is.
     */
    public record TimetablesView(boolean unlocked, List<TimetableView> standards, List<TimetableView> list, double dayHours,
                                 List<Integer> windows, int today) {
        public static final TimetablesView EMPTY = new TimetablesView(false, List.of(new TimetableView("", List.of(), List.of(), false)), List.of(), 8, List.of(), 0);
        public static final StreamCodec<ByteBuf, TimetablesView> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, TimetablesView::unlocked,
                TimetableView.STREAM_CODEC.apply(ByteBufCodecs.list()), TimetablesView::standards,
                TimetableView.STREAM_CODEC.apply(ByteBufCodecs.list()), TimetablesView::list,
                ByteBufCodecs.DOUBLE, TimetablesView::dayHours,
                ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()), TimetablesView::windows,
                ByteBufCodecs.VAR_INT, TimetablesView::today,
                TimetablesView::new);

        /** The hours a block kind's workplaces can be worked (a profession's block kind), or 0. */
        public int window(String block) {
            Integer w = byBlock().get(block);
            return w == null ? 0 : w;
        }

        private Map<String, Integer> byBlock() {
            Map<String, Integer> out = new HashMap<>();
            for (int i = 0; i < windows.size() && i < dev.concord.sim.Professions.ALL.size(); i++) {
                out.put(dev.concord.sim.Professions.ALL.get(i).block(), windows.get(i));
            }
            return out;
        }

        /** The hours of this block that count. */
        public int effective(BlockView b) {
            return dev.concord.sim.Timetables.effective(b.block(), byBlock());
        }

        /** Hours of a day that count. */
        public int hours(DayView t) {
            int m = 0;
            for (BlockView b : t.blocks()) m |= effective(b);
            return dev.concord.sim.Timetables.hours(m & ~(1 << Math.floorMod(t.meal(), 24)));
        }

        /** The standard week (standards' first; the rest are the jobs'). */
        public TimetableView standard() {
            return standards.get(0);
        }

        /** The jobs with someone in them, and the hours each keeps. */
        public List<TimetableView> jobs() {
            return standards.subList(1, standards.size());
        }

        /** The timetable this villager keeps: the one listing them, else the standard week. */
        public TimetableView of(UUID villager) {
            for (TimetableView t : list) if (t.members().contains(villager)) return t;
            for (TimetableView t : standards) if (t.members().contains(villager)) return t;
            return standard();
        }
    }

    private static TimetablesView timetables(ConcordData data, Colony colony) {
        List<VillagerRecord> all = new ArrayList<>();
        for (Settlement s : data.settlementsOf(colony)) all.addAll(data.villagersOf(s));
        boolean unlocked = dev.concord.settlement.Shifts.timekeeping(colony);
        List<TimetableView> list = new ArrayList<>();
        for (dev.concord.sim.Timetables.Week t : colony.timetables()) {
            List<UUID> members = new ArrayList<>();
            for (VillagerRecord v : all) if (unlocked && v.timetable().equals(t.name())) members.add(v.id());
            list.add(new TimetableView(t.name(), days(t), members, false));
        }
        List<TimetableView> standards = new ArrayList<>();
        standards.add(new TimetableView("", days(dev.concord.settlement.Shifts.standardOf(colony)), List.of(), false));
        // The jobs somebody has, with those who keep their job's hours (the rest are on a timetable of their own).
        Map<dev.concord.sim.Professions.Profession, List<UUID>> jobs = new HashMap<>();
        for (VillagerRecord v : all) {
            var job = dev.concord.settlement.Jobs.known(v.settlementId(), v.workplace());
            if (job == null) continue;
            List<UUID> on = jobs.computeIfAbsent(job, k -> new ArrayList<>());
            if (!unlocked || colony.timetable(v.timetable()).isEmpty()) on.add(v.id());
        }
        for (var job : dev.concord.sim.Professions.ALL) {
            if (jobs.containsKey(job)) standards.add(new TimetableView(dev.concord.sim.Timetables.Week.JOBS + job.id(),
                    days(dev.concord.settlement.Shifts.jobWeek(colony, job)), jobs.get(job), dev.concord.settlement.Shifts.ownHours(colony, job)));
        }
        return new TimetablesView(unlocked, standards, list,
                ConcordConfig.FATIGUE_BASELINE.get(), List.copyOf(ConcordConfig.windows().values()), dev.concord.settlement.Shifts.today());
    }

    private static List<DayView> days(dev.concord.sim.Timetables.Week w) {
        return w.days().stream().map(t -> new DayView(blocks(t), meals(t), t.meal())).toList();
    }

    private static List<MealView> meals(dev.concord.sim.Timetables.Timetable t) {
        return dev.concord.settlement.Economy.sittings(t).stream().map(m -> new MealView(m.hour(), m.kind())).toList();
    }

    private static List<BlockView> blocks(dev.concord.sim.Timetables.Timetable t) {
        return t.blocks().stream().map(b -> new BlockView(b.kind(), b.start(), b.end())).toList();
    }

    /** The admin page each player last said they have open (server side, by player). */
    private static final Map<UUID, String> PAGES = new HashMap<>();

    /** A player's admin menu is on this page (a path, as AdminPages reads it): later snapshots are built for it. */
    public static void viewing(ServerPlayer player, String page) {
        PAGES.put(player.getUUID(), page.length() > 128 ? "" : page);
    }

    public static void register(net.neoforged.bus.api.IEventBus bus) {
        bus.addListener(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent.class,
                e -> PAGES.remove(e.getEntity().getUUID()));
        bus.addListener(net.neoforged.neoforge.event.server.ServerStoppedEvent.class, e -> PAGES.clear());
    }

    /** The snapshot for the page the player last said they have open. */
    public static AdminSnapshotPayload forPlayer(ServerPlayer player) {
        return forPlayer(player, PAGES.getOrDefault(player.getUUID(), ""));
    }

    /** The snapshot for a page: every settlement in brief, and what that page needs of its own settlement. */
    public static AdminSnapshotPayload forPlayer(ServerPlayer player, String page) {
        ConcordData data = ConcordData.get(player.server);
        Basis basis = new Basis(Math.max(1, 24000 / ConcordConfig.MEAL_INTERVAL.get()), page);
        Colony colony = data.colonyOf(player.getUUID()).orElse(null);
        if (colony == null) {
            return new AdminSnapshotPayload(false, ColonyView.NONE, List.of(), basis, ResearchView.EMPTY, TimetablesView.EMPTY);
        }
        AdminPages.View view = AdminPages.of(page);
        List<SettlementView> list = new ArrayList<>();
        List<NameView> names = new ArrayList<>();
        Map<UUID, List<UUID>> children = new HashMap<>();
        for (Settlement s : data.settlementsOf(colony)) {
            for (VillagerRecord v : data.villagersOf(s)) {
                if (v.parent() != null) children.computeIfAbsent(v.parent(), k -> new ArrayList<>()).add(v.id());
                if (v.otherParent() != null) children.computeIfAbsent(v.otherParent(), k -> new ArrayList<>()).add(v.id());
            }
        }
        for (Settlement s : data.settlementsOf(colony)) {
            ServerLevel level = player.server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(s.dimension())));
            boolean loaded = level != null && level.isLoaded(s.townHall());
            java.util.Set<AdminPages.Section> detail = view.of(s.id());
            boolean work = loaded && detail.contains(AdminPages.Section.WORK);
            boolean structures = loaded && detail.contains(AdminPages.Section.STRUCTURES);
            if (loaded) names.addAll(dev.concord.settlement.Buildings.names(level, data, s));
            Homes.Result homes = loaded ? Homes.compute(level, data, s) : null;
            Beds beds = homes == null ? new Beds(0, 0, 0) : new Beds(homes.proper(), homes.makeshift(), homes.overcrowded());
            double food = loaded ? Meals.foodServings(level, data, s) : s.foodBalance() / ConcordConfig.MEAL_POINTS.get();
            double need = loaded ? dev.concord.settlement.Economy.mealsPerDay(level, data, s) : 0;
            WagesView wages = loaded && detail.contains(AdminPages.Section.WAGES) ? dev.concord.settlement.Wages.view(level, data, s) : WagesView.EMPTY;
            CurrencyView currency = loaded && detail.contains(AdminPages.Section.WAGES) ? dev.concord.settlement.Mint.view(level, data, s) : CurrencyView.NONE;
            int stockpiles = loaded ? dev.concord.settlement.Stockpile.places(level, data, s).size() : 0;
            double water = !loaded || dev.concord.settlement.Water.tanks(level, data, s).isEmpty() ? -1 : dev.concord.settlement.Water.onHand(level, data, s);
            List<WorkplaceView> jobs = loaded ? dev.concord.settlement.Jobs.view(level, data, s) : List.of();
            List<BuildingView> buildings = structures ? dev.concord.settlement.Buildings.view(level, data, s, homes) : List.of();
            List<String> policies = new ArrayList<>();
            for (Policies.Policy p : Policies.ALL) {
                policies.add(p.id() + "=" + Policies.get(s.policies(), p));
            }
            List<VillagerView> villagers = new ArrayList<>();
            List<VillagerRecord> records = data.villagersOf(s);
            long now = level == null ? 0 : level.getGameTime();
            Map<BlockPos, dev.concord.settlement.Labour.Plan> plans = new HashMap<>();
            Map<BlockPos, List<List<Long>>> fields = new HashMap<>();
            for (int i = 0; i < records.size(); i++) {
                VillagerRecord v = records.get(i);
                List<Double> meals = new ArrayList<>();
                for (double m : v.meals()) meals.add(m);
                Homes.Bed bed = homes == null ? null : homes.homes().get(v.id());
                Home home = bed == null ? new Home(BlockPos.ZERO, 0, false) : new Home(bed.head(), bed.quality(), bed.house() != null);
                java.util.Optional<FarmViewPayload.Worker> farmer = java.util.Optional.empty();
                BlockPos farm = work ? dev.concord.settlement.Shifts.farmOf(level, data, v) : null;
                if (farm != null) {
                    dev.concord.settlement.Labour.Plan plan = plans.computeIfAbsent(farm, f -> dev.concord.settlement.Labour.plan(level, data, s, f));
                    List<List<Long>> fs = fields.computeIfAbsent(farm, f -> dev.concord.settlement.FarmView.fields(level, data, f));
                    farmer = java.util.Optional.of(dev.concord.settlement.FarmView.worker(level, v, farm, plan, fs));
                }
                List<Skill> worked = new ArrayList<>();
                for (dev.concord.sim.Works.Work k : dev.concord.sim.Works.ALL) {
                    if (k != dev.concord.sim.Works.CARRYING && v.worked(k.id()) > 0) worked.add(new Skill(k.id(), v.worked(k.id())));
                }
                for (String own : new java.util.TreeSet<>(v.worked().keySet())) {
                    if (dev.concord.sim.Works.machines(own) && v.worked(own) > 0) worked.add(new Skill(own, v.worked(own)));
                }
                // Only People shows these, and they're the costly part (walks, farm plans).
                Work labour = new Work(worked, farmer,
                        java.util.Optional.ofNullable(work ? dev.concord.settlement.Workshops.of(level, data, v) : null)
                                .map(shop -> dev.concord.settlement.Workshops.worker(level, v, shop))
                                .or(() -> java.util.Optional.ofNullable(work ? dev.concord.settlement.Mines.of(level, data, v) : null)
                                        .map(mine -> dev.concord.settlement.Mines.worker(level, v, mine)))
                                .or(() -> java.util.Optional.ofNullable(work ? dev.concord.settlement.Forests.of(level, data, v) : null)
                                        .map(lodge -> dev.concord.settlement.Forests.worker(level, v, lodge)))
                                .or(() -> java.util.Optional.ofNullable(work ? dev.concord.settlement.Clamps.of(level, data, v) : null)
                                        .map(clamp -> dev.concord.settlement.Clamps.worker(level, v, clamp)))
                                .or(() -> java.util.Optional.ofNullable(work ? dev.concord.settlement.Kilns.of(level, data, v) : null)
                                        .map(kiln -> dev.concord.settlement.Kilns.worker(level, v, kiln)))
                                .or(() -> java.util.Optional.ofNullable(work ? dev.concord.settlement.Beehives.of(level, data, v) : null)
                                        .map(oven -> dev.concord.settlement.Beehives.worker(level, v, oven)))
                                .or(() -> java.util.Optional.ofNullable(work ? dev.concord.settlement.Smelters.of(level, data, v) : null)
                                        .map(furnace -> dev.concord.settlement.Smelters.worker(level, v, furnace)))
                                .or(() -> java.util.Optional.ofNullable(work ? dev.concord.settlement.TarStills.of(level, data, v) : null)
                                        .map(still -> dev.concord.settlement.TarStills.worker(level, v, still)))
                                .or(() -> java.util.Optional.ofNullable(work ? dev.concord.settlement.Pens.of(level, data, v) : null)
                                        .map(pen -> dev.concord.settlement.Pens.worker(level, v, pen)))
                                .or(() -> java.util.Optional.ofNullable(work ? dev.concord.settlement.Markets.of(level, data, v) : null)
                                        .map(market -> dev.concord.settlement.Markets.worker(level, v, market))),
                        work ? dev.concord.settlement.Walking.view(level, data, s, v) : java.util.Optional.empty(),
                        work ? dev.concord.settlement.Villagers.doing(level, data, v) : loaded ? "" : "away");
                List<Parent> parents = new ArrayList<>();
                if (v.parent() != null) parents.add(new Parent(v.parent(), v.parentName()));
                if (v.otherParent() != null) parents.add(new Parent(v.otherParent(), v.otherParentName()));
                Kin kin = new Kin(v.aged() ? Math.max(0, now - v.birthday()) : 0, v.lifespan(), parents,
                        children.getOrDefault(v.id(), List.of()), dev.concord.settlement.Births.maturing(v, now));
                var part = dev.concord.settlement.Productivity.of(v);
                Loyalty.Factors loyal = dev.concord.settlement.Productivity.loyalty(level, data, v, homes == null ? 0 : homes.housing(v.id()));
                Output output = new Output(loyal.work(), part.loyalty(), part.fatigue(),
                        v.fatigue(), new Strain(v.strainDays(), dev.concord.settlement.Productivity.employedNightShare(data, v)),
                        v.workToday() / 1000.0);
                var slip = dev.concord.settlement.Economy.slip(player.server, v);
                PayView pay = new PayView(loyal.finances(), dev.concord.settlement.Economy.payFactor(player.server, v), slip.going(), slip.meals(), slip.basket(),
                        new Holdings(dev.concord.settlement.Purses.count(dev.concord.data.EconomyData.get(player.server).villager(v.id())),
                                dev.concord.settlement.Economy.savings(level, data, v), dev.concord.settlement.Economy.larderDays(level, data, v)));
                Who who = new Who(v.name(), v.foresight(), v.optimism(), dev.concord.settlement.Births.dueIn(v, now),
                        dev.concord.settlement.Births.restIn(v, now), kin);
                villagers.add(new VillagerView(v.id(), who, new Factors(new Needs(loyal.food(), loyal.housing(), loyal.water()), Math.max(0, now - v.arrivedGameTime()), pay, meals, home),
                        body(level, data, v, now), labour, output));
            }
            BirthsView births = dev.concord.settlement.Births.view(player.server, s);
            Summary summary = new Summary(s.id(), s.name(), s.townHall(), s.capital(), s.chunkCount(), s.enclosed());
            List<LinkView> links = structures ? dev.concord.settlement.Logistics.view(level, data, s) : List.of();
            list.add(new SettlementView(summary, new Stats(beds, new Larder(food, stockpiles, need, water), wages, births, currency), policies, villagers, jobs,
                    new Structures(buildings, links, dev.concord.settlement.Logistics.unlocked(data, s),
                            structures ? dev.concord.settlement.Logistics.exports(level, data, s) : List.of(),
                            structures ? dev.concord.settlement.Logistics.nodes(level, data, s) : List.of(),
                            structures ? dev.concord.settlement.Rooms.shared(level, buildings) : List.of())));
        }
        ColonyView colonyView = new ColonyView(colony.name(),
                colony.events().stream().map(e -> new EventView(e.time(), e.kind(), e.args())).toList(), names);
        return new AdminSnapshotPayload(true, colonyView, list, basis,
                dev.concord.settlement.Research.view(player.server, data, colony), timetables(data, colony));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static Body body(ServerLevel level, ConcordData data, VillagerRecord v, long now) {
        var st = dev.concord.settlement.Stranded.state(v.id());
        String job = "";
        List<BlockPos> places = dev.concord.settlement.Shifts.placesOf(data, v);
        BlockPos first = places.isEmpty() ? null : places.get(0);
        if (first != null) {
            BlockPos w = first;
            dev.concord.sim.Professions.Profession p = level == null ? dev.concord.sim.Professions.FARMER : dev.concord.settlement.Jobs.professionAt(level, w);
            String named = level == null ? "" : data.structureName(dev.concord.settlement.SettlementService.dimensionId(level), w);
            String where = !named.isEmpty() ? named
                    : net.minecraft.network.chat.Component.translatable("concord.workplace." + p.workplace(), w.getX() + " " + w.getY() + " " + w.getZ()).getString();
            // A farmer's skill shows in the Farm screen and People → Work; the others' here.
            job = p == dev.concord.sim.Professions.FARMER ? where : where + " · " + dev.concord.sim.Techs.skill(v.worked(p.work().id())).name().toLowerCase();
            if (places.size() > 1) job += " +" + (places.size() - 1);
        }
        final String label = job;
        BlockPos at = first == null ? BlockPos.ZERO : first;
        return st.map(x -> new Body(true, x.at(), (int) (dev.concord.settlement.Stranded.ticksLeft(x, now) / 20), label, at, v.pinned()))
                .orElse(new Body(v.entity() != null, BlockPos.ZERO, -1, label, at, v.pinned()));
    }
}
