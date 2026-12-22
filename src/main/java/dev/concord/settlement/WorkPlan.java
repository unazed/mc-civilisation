package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Professions;
import dev.concord.sim.Techs;
import dev.concord.sim.Works;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;

/**
 * One villager's work, step by step, the same with a body (entity.WorkGoal walks it) or without
 * (Unseen runs it, walks costed from their paths).
 *
 * <p><b>A job is a list of duties</b> ({@link #duties}), the most pressing first: each says where
 * it's done right now (nowhere: it isn't due), what's done there, and what it's called. On shift
 * the first duty that's due is gone to; whoever runs the plan gets the villager there and calls
 * {@link #arrive}, which does it and picks again (or keeps them there, the ticks used: tending,
 * digging, turning a quern). A duty that's due but can't be done says what it waits for
 * ({@link #blocked}), and nothing below it is tried. A walk that can't be made ({@link #giveUp})
 * leaves the place alone a while. With nothing to do they take a breather.
 *
 * <p>Everything else is written here once, and a job's own file is only its duties: hauling
 * ({@link #HAUL} is a line in the list saying when it's time to; what they carry goes round the
 * stockpiles a haul plan names (Logistics#round) by their workplace's rules, a haul once begun runs
 * to its end, and what no stockpile has room for is thrown away), the workplace's own store
 * (settlement/Stores), work that takes time ({@link #once}, {@link #after}, {@link #pieces},
 * {@link #stay}), a place worked from one spot ({@link #spot}) or one of many ({@link #nearest},
 * {@link #anyOf}). Off shift a plan only hauls, and goes on errands
 * (settlement/Errands: shopping). A villager with no job and a load follows
 * {@link Hauling}, which only hauls.
 */
public abstract class WorkPlan {
    /** A breather after a haul or with nothing to do; how long a place that couldn't be used is left alone (ticks). */
    public static final int REST_TICKS = 100, SKIP_TICKS = 600;

    /** What they're on their way to: a haul's stop, their workplace's own store (to put away, or to cart a load on), a duty of their job's, or, off shift, an errand. */
    private enum Step { HAUL, STORE, CART, DUTY, ERRAND }

    /** What a duty returns besides ticks used: the visit's done (on to the next), or done with a breather. */
    protected static final double NEXT = 0, BREATHER = -1;

    private Step step;
    protected Access.Destination target;
    /** The duty they're on their way to or at, and what it's called (a status). */
    private Duty duty;
    private String doing;
    /** Ticks spent at the target so far, and what the work there takes (0: not worked out yet). */
    protected double spent, needs;
    /** Something didn't fit in their hands: nothing more is picked up until some of the load is gone. */
    protected boolean laden;
    /** The haul under way: the stops still to make, and the stockpiles it has been to. */
    private final ArrayDeque<Logistics.Stop> stops = new ArrayDeque<>();
    private final Set<BlockPos> visited = new HashSet<>();
    /** Something planned for a stop didn't fit there after all. */
    private boolean spilled;
    /** Places that couldn't be walked to or used, and until when (game time) they're left alone. */
    private final Map<BlockPos, Long> skip = new HashMap<>();
    private long planAfter, restUntil;
    /** A load taken out of their workplace's store, on its way to the stockpiles: it isn't put back in the store. */
    private boolean carting;
    /** Where they were last on shift, until they've taken a load from its store on leaving (null: not since). */
    private BlockPos leftWork;
    /** The errand they're off on (null: none). */
    private Errands.Trip errand;
    /** The workplace whose store a load is being taken from. */
    private BlockPos cartedFrom;
    /** What they're waiting for when there's nothing to do (a status; null: just waiting), and whether a duty said so this pick. */
    private String waiting;
    private boolean blocked;

    // ---- the professions worked through a plan ----

    /** What a worker's time on shift adds to their workplace's day (Economy). */
    private interface Accrual {
        void add(MinecraftServer server, Settlement s, VillagerRecord v, BlockPos at, long ticks);
    }

    private record Trade(Supplier<WorkPlan> plan, Accrual accrue) {
    }

    private static final Map<Professions.Profession, Trade> TRADES = Map.ofEntries(Map.entry(Professions.SMELTER, new Trade(SmelterWork::new, Economy::furnaceWork)),
            Map.entry(Professions.FARMER, new Trade(FarmerWork::new, Economy::farmWork)),
            Map.entry(Professions.MINER, new Trade(MinerWork::new, Economy::mineWork)),
            Map.entry(Professions.WORKSHOP, new Trade(WorkshopWork::new, Economy::workshopWork)),
            Map.entry(Professions.FORESTER, new Trade(ForesterWork::new, Economy::forestWork)),
            Map.entry(Professions.COLLIER, new Trade(CollierWork::new, Economy::clampWork)),
            Map.entry(Professions.STILLMAN, new Trade(StillmanWork::new, Economy::stillWork)),
            Map.entry(Professions.HERDER, new Trade(HerderWork::new, Economy::penWork)),
            // What's sold took its work where it was made: a shopkeeper adds none to it.
            Map.entry(Professions.SHOPKEEPER, new Trade(ShopkeeperWork::new, (server, s, v, at, ticks) -> { })));

    /** The profession worked through a plan at a place (a loaded farm, mine or workshop), or null. */
    public static Professions.Profession plannedAt(ServerLevel level, BlockPos pos) {
        Professions.Profession p = Jobs.worked(level, pos);
        return p != null && TRADES.containsKey(p) ? p : null;
    }

    /** The profession whose plan a villager follows now: on shift, their workplace's; off it, the first of their week's places with one; or null. */
    public static Professions.Profession professionOf(ServerLevel level, ConcordData data, VillagerRecord v) {
        Professions.Profession now = plannedAt(level, Shifts.workingAt(level, v));
        if (now != null) return now;
        for (BlockPos p : Shifts.placesOf(data, v)) {
            Professions.Profession q = plannedAt(level, p);
            if (q != null) return q;
        }
        return null;
    }

    /**
     * The plan a villager should be following: the one they have, if it's still the right one; else
     * a new one (the old one stopped). A villager with no job and a load hauls it, or goes on an errand; with neither to do, null.
     */
    public static WorkPlan follow(WorkPlan now, ServerLevel level, ConcordData data, VillagerRecord v, Carrier hands) {
        Professions.Profession p = professionOf(level, data, v);
        boolean none = p == null && hands.carriedCount() == 0 && !(now != null && now.errand() != null) && !errands(level, data, v);
        if (now != null && !none && Objects.equals(now.profession(), p)) return now;
        if (now != null) now.stop(v);
        if (none) return null;
        return p == null ? new Hauling() : TRADES.get(p).plan().get();
    }

    /**
     * A pass's time on shift at a workplace worked through a plan: experience and fatigue
     * (Productivity), and its share of the workplace's day (Economy). With a body or without.
     */
    public static void worked(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, BlockPos at, long ticks) {
        Professions.Profession p = plannedAt(level, at);
        if (p == null) return;
        Productivity.worked(level, data, v, p, ticks);
        Toolkits.worked(level, data, s, v, at, ticks);
        TRADES.get(p).accrue().add(level.getServer(), s, v, at, ticks);
    }

    // ---- what they're doing, for the screens ----

    private static final Map<UUID, String> STATUS = new HashMap<>();

    /** What a worker is doing, as the last part of a lang key (each plan's own words), or null: waiting. */
    public static String status(UUID villager) {
        return STATUS.get(villager);
    }

    protected static void setStatus(UUID villager, String status) {
        if (status == null) STATUS.remove(villager);
        else STATUS.put(villager, status);
    }

    /** They're gone: their status goes. */
    public static void forget(UUID villager) {
        STATUS.remove(villager);
    }

    public static void clear() {
        STATUS.clear();
    }

    // ---- a job's part: its duties ----

    /** A turn of theirs: who, where they stand, and the workplace they're on shift at (null: off shift). */
    protected record Turn(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, BlockPos here) {
        public boolean carrying() {
            return hands.carriedCount() > 0;
        }

        /** How quick a practised hand is at a work (never under a quarter), with the tool they have for it at their workplace. */
        public double skill(Works.Work work) {
            double tool = here == null ? 1 : dev.concord.sim.Tools.speed(data.tool(SettlementService.dimensionId(level), here, v.id()), work);
            return Math.max(0.25, Techs.skill(v.worked(work.id())).multiplier) * tool;
        }
    }

    /** Where a duty's done right now: null, it isn't due (or, having said {@link #blocked}, it's due and can't be done). */
    protected interface Where {
        Access.Destination find(Turn t);
    }

    /** What's done there with up to ticks of time: the ticks used staying on, NEXT or BREATHER. */
    protected interface Does {
        double at(Turn t, double ticks);
    }

    /** A word for it (a lang key's last part). */
    protected interface Says {
        String of(Turn t);
    }

    /** One thing a job does: a line of its list. */
    protected static final class Duty {
        private final Says name;
        private final Where where;
        private final Does does;
        private final Predicate<Turn> hauls;

        private Duty(Says name, Where where, Does does, Predicate<Turn> hauls) {
            this.name = name;
            this.where = where;
            this.does = does;
            this.hauls = hauls;
        }
    }

    protected static Duty duty(String name, Where where, Does does) {
        return new Duty(t -> name, where, does, null);
    }

    /** A duty whose name depends on what's found (sowing or harvesting): asked once the target's set. */
    protected static Duty duty(Says name, Where where, Does does) {
        return new Duty(name, where, does, null);
    }

    /** Hauling's place in the list: with something in hand, when this holds. */
    protected static Duty haul(Predicate<Turn> when) {
        return new Duty(null, null, null, when);
    }

    /** With something in hand, it's carried off before anything below. */
    protected static final Duty HAUL = haul(t -> true);

    /** A reason that isn't shown: they just wait. */
    protected static final String QUIETLY = "";

    /** Nothing below is tried while there's a reason (null: none, go on). */
    protected final Duty stopIf(Says why) {
        return duty("waiting", t -> {
            String reason = why.of(t);
            return reason == null ? null : blocked(reason);
        }, (t, ticks) -> NEXT);
    }

    /** The profession this plan is for (null: none, only hauling). */
    public abstract Professions.Profession profession();

    /** The job's duties on shift at their workplace (t.here()), the most pressing first. */
    protected abstract List<Duty> duties(Turn t);

    /** Before the duties are gone through: what a job looks up once a pick (its structure's state). */
    protected void begin(Turn t) {
    }

    /** Whatever's under way that isn't a haul is let go (a task's claims, say). */
    protected void drop(VillagerRecord v) {
    }

    /** A walk to the target couldn't be made: anything of the profession's own to let go of. */
    protected void gaveUp(ServerLevel level, VillagerRecord v) {
    }

    /** Whether a haul's end is followed by a breather. */
    protected boolean restsAfterHaul() {
        return true;
    }

    /** Called every tick with a body, every step without: what must be kept up while under way (claims). */
    public void keep(ServerLevel level, VillagerRecord v) {
    }

    /** How near a body must be to the target's blocks to be there. */
    public double reach() {
        return 2.5;
    }

    /** Whether a body is out of sight right now (underground). */
    public boolean hidden() {
        return false;
    }

    /**
     * Without a body, already at work: blocks to the target if it's a hop that needn't be planned
     * as a path (from plot to plot over open fields), else NaN.
     */
    public double hop(BlockPos at, Access.Destination to) {
        return Double.NaN;
    }

    /** Without a body: once a pass, what their being there does by itself (tending a patch). */
    public void pass(ServerLevel level, VillagerRecord v) {
    }

    // ---- what duties are made of ----

    /** Whether their hands take no more. */
    protected boolean full(Turn t) {
        return laden || t.hands().room() <= 0;
    }

    /** The duty's due and can't be done: what they wait for (a status; QUIETLY: none shown). Nothing below it is tried. */
    protected Access.Destination blocked(String why) {
        blocked = true;
        if (waiting == null && !QUIETLY.equals(why)) waiting = why;
        return null;
    }

    /** A place worked from one spot: where to stand by it, or blocked (it can't be got to, or is being left alone). */
    protected Access.Destination spot(Turn t, BlockPos place, Supplier<Access.Destination> by) {
        if (skipped(t.level(), place)) return blocked("unreachable");
        Access.Destination to = by.get();
        return to != null ? to : blocked("unreachable");
    }

    /** The nearest wanted place of these to where they stand, their own share first, passing over those left alone. */
    protected BlockPos nearest(Turn t, Iterable<Long> places, Set<Long> mine, Predicate<BlockPos> wanted) {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        boolean bestMine = false;
        for (long p : places) {
            boolean own = mine.contains(p);
            if (bestMine && !own) continue; // their own share first, then help elsewhere
            BlockPos place = Farms.unpack(p);
            if (skipped(t.level(), place) || !wanted.test(place)) continue;
            double d = t.at().distToCenterSqr(place.getX() + 0.5, place.getY() + 1, place.getZ() + 0.5);
            if (d < bestD || own && !bestMine) {
                bestD = d;
                best = place;
                bestMine = own;
            }
        }
        return best;
    }

    /** Any one wanted place of these that isn't being left alone. */
    protected BlockPos anyOf(Turn t, Iterable<Long> places, Predicate<BlockPos> wanted) {
        List<BlockPos> left = new java.util.ArrayList<>();
        for (long p : places) {
            BlockPos place = Farms.unpack(p);
            if (!skipped(t.level(), place) && wanted.test(place)) left.add(place);
        }
        return left.isEmpty() ? null : left.get(t.level().random.nextInt(left.size()));
    }

    /** Done in a moment. */
    protected static Does once(Consumer<Turn> act) {
        return (t, ticks) -> {
            if (t.here() != null) act.accept(t);
            return NEXT;
        };
    }

    /** Done once so long has been spent there (worked out on arriving, kept in {@link #needs}). */
    protected final Does after(ToDoubleFunction<Turn> takes, Consumer<Turn> act) {
        return (t, ticks) -> {
            if (t.here() == null) return NEXT;
            if (needs <= 0) needs = takes.applyAsDouble(t);
            double used = Math.min(ticks, needs - spent);
            spent += Math.max(0, used);
            if (spent < needs) return used;
            act.accept(t);
            return NEXT;
        };
    }

    /** A piece at a time, each taking so long, for as long as the piece says there's more. */
    protected final Does pieces(ToDoubleFunction<Turn> each, Predicate<Turn> piece) {
        return (t, ticks) -> {
            if (t.here() == null) return NEXT;
            spent += ticks;
            double per = each.applyAsDouble(t);
            while (spent >= per) {
                spent -= per;
                if (!piece.test(t)) return NEXT;
            }
            return ticks;
        };
    }

    /** Staying on for up to so long while it holds (what that does, by the ticks stayed), then a breather. */
    protected final Does stay(double most, Predicate<Turn> holds, BiConsumer<Turn, Double> does) {
        return (t, ticks) -> {
            if (t.here() == null || !holds.test(t)) return NEXT;
            double used = Math.min(ticks, most - spent);
            if (used <= 0) return BREATHER;
            spent += used;
            does.accept(t, used);
            return used;
        };
    }

    // ---- the shared steps ----

    public Access.Destination target() {
        return target;
    }

    public boolean hauling() {
        return step == Step.HAUL || step == Step.STORE || step == Step.CART;
    }

    /** The errand they're on their way to off shift, or at, or null. */
    public Errands.Trip errand() {
        return step == Step.ERRAND && target != null ? errand : null;
    }

    /** Whether, off shift, there's an errand they might go on now: so a villager with nothing else to do is still asked. */
    public static boolean errands(ServerLevel level, ConcordData data, VillagerRecord v) {
        return data.settlement(v.settlementId()).map(s -> Errands.ready(level, data, s, v)).orElse(false);
    }

    /** Whether they're on their way to this duty, or at it. */
    protected boolean on(Duty d) {
        return step == Step.DUTY && duty == d && target != null;
    }

    public boolean resting(ServerLevel level) {
        return level.getGameTime() < restUntil;
    }

    public void rest(ServerLevel level) {
        restUntil = Math.max(restUntil, level.getGameTime() + REST_TICKS);
    }

    /** Their workplace for this plan if they're on shift there right now, else null. */
    public BlockPos onShiftAt(ServerLevel level, VillagerRecord v) {
        if (profession() == null) return null;
        BlockPos w = Shifts.workingAt(level, v);
        return w != null && profession().equals(plannedAt(level, w)) ? w : null;
    }

    /** Their workplace for this plan: where they're on shift, else the first of their week's; null if none. */
    public BlockPos workplace(ServerLevel level, ConcordData data, VillagerRecord v) {
        BlockPos now = onShiftAt(level, v);
        if (now != null || profession() == null) return now;
        for (BlockPos p : Shifts.placesOf(data, v)) if (profession().equals(plannedAt(level, p))) return p;
        return null;
    }

    private boolean go(Step to) {
        step = to;
        return true;
    }

    protected void skip(ServerLevel level, BlockPos pos, long ticks) {
        skip.put(pos.immutable(), level.getGameTime() + ticks);
    }

    protected boolean skipped(ServerLevel level, BlockPos pos) {
        Long until = skip.get(pos);
        return until != null && until > level.getGameTime();
    }

    /** The places being left alone right now. */
    protected Set<BlockPos> skipped(ServerLevel level) {
        long now = level.getGameTime();
        skip.values().removeIf(until -> until <= now);
        return new HashSet<>(skip.keySet());
    }

    private Turn turn(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        return new Turn(level, data, s, v, hands, at, onShiftAt(level, v));
    }

    /** What to do next, and where (false: nothing for now, and the status says what they wait for). */
    public final boolean choose(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        return choose(turn(level, data, s, v, hands, at));
    }

    private boolean choose(Turn t) {
        target = null;
        boolean ok = !resting(t.level()) && pick(t);
        if (!ok) {
            target = null;
            drop(t.v());
        }
        setStatus(t.v().id(), ok ? (hauling() ? "hauling" : doing) : waiting);
        return ok;
    }

    private boolean pick(Turn t) {
        waiting = null;
        if (!t.carrying()) {
            stops.clear();
            visited.clear();
            spilled = false;
            laden = false;
            carting = false;
        }
        if (t.here() != null) {
            leftWork = t.here();
            if (carting) return haul(t);
            // Their workplace's own store holds a load: it's carted on before anything else is made.
            if (!t.carrying() && cart(t, t.here(), Carrier.limit())) return true;
            return pickAt(t);
        }
        drop(t.v());
        if (t.carrying()) return haul(t); // off shift: carrying in what's in hand
        // Leaving work: one load of what's in its store goes with them.
        BlockPos left = leftWork;
        leftWork = null;
        if (left != null && cart(t, left, 1)) return true;
        spent = 0;
        errand = Errands.choose(t.level(), t.data(), t.s(), t.v(), t.at());
        if (errand == null) return false;
        target = errand.to();
        doing = errand.errand().doing();
        return go(Step.ERRAND);
    }

    /** On shift: a haul under way goes on; else the first of the job's duties that's due. */
    private boolean pickAt(Turn t) {
        spent = 0;
        needs = 0;
        duty = null;
        if (!stops.isEmpty() && t.carrying() && haul(t)) return true;
        begin(t);
        for (Duty d : duties(t)) {
            if (d.hauls != null) {
                if (t.carrying() && d.hauls.test(t) && haul(t)) return true;
                continue;
            }
            blocked = false;
            Access.Destination to = d.where.find(t);
            if (to != null) {
                target = to;
                duty = d;
                doing = d.name.of(t);
                return go(Step.DUTY);
            }
            if (blocked) return false;
        }
        return false;
    }

    /**
     * At the target, with up to ticks of time there. Returns the ticks used staying on, or 0 when
     * the visit's done: then the next target is picked (null: none, for now).
     */
    public final double arrive(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, double ticks) {
        if (target == null || step == null) return 0;
        Turn t = turn(level, data, s, v, hands, at);
        if (step == Step.HAUL) {
            deliver(t);
            if (stops.isEmpty() && restsAfterHaul()) { // the haul's over: a breather
                rest(level);
                stop(v);
                return 0;
            }
        } else if (step == Step.ERRAND) {
            spent += ticks;
            if (spent < errand.errand().takes()) return ticks;
            Errands.Trip on = errand.errand().done(level, data, s, v, hands, errand.place());
            hands.gesture();
            if (on != null) { // on to where it takes them next, whatever's in hand
                errand = on;
                target = on.to();
                spent = 0;
                return 0;
            }
        } else if (step == Step.STORE) {
            putAway(t);
        } else if (step == Step.CART) {
            BlockPos of = t.here() != null ? t.here() : cartedFrom;
            hands.carry(Stores.take(level, target.key(), hands.room(), of == null ? x -> true : Stores.going(level, data, of, target.key())));
            carting = hands.carriedCount() > 0;
            if (carting) hands.gesture();
        } else {
            int before = hands.carriedCount();
            double used = duty == null ? NEXT : duty.does.at(t, ticks);
            if (hands.carriedCount() < before) laden = false;
            if (used > 0) return used;
            if (used == BREATHER) {
                rest(level);
                stop(v);
                return 0;
            }
        }
        next(t);
        return 0;
    }

    /** A walk that can't be made: the place is left alone for a while (a stockpile drops out of the haul). */
    public final void giveUp(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        if (target != null) skip(level, target.key(), SKIP_TICKS);
        if (step == Step.HAUL) stops.poll();
        if (step == Step.ERRAND) Errands.later(level, errand.errand(), v);
        gaveUp(level, v);
        next(turn(level, data, s, v, hands, at));
    }

    /** Stops: what they were doing is dropped. */
    public final void stop(VillagerRecord v) {
        target = null;
        drop(v);
        setStatus(v.id(), waiting);
    }

    public String describe(ServerLevel level) {
        String name = profession() == null ? "carrying in" : profession().workplace() + " work";
        if (target == null || step == null) return name;
        return name + ": " + (hauling() ? "hauling" : doing) + " at " + target.key().toShortString();
    }

    /** Picks the next thing to go to, or stops (target null) for a breather if there's nothing. */
    private void next(Turn t) {
        if (!choose(t)) {
            target = null;
            rest(t.level());
        }
    }

    // ---- hauling ----

    /**
     * To the haul's next stop, planning one from what's in hand if none is under way. False once
     * there's nowhere to go. On shift at a workplace with a store of its own that has room, what's
     * in hand goes there instead (unless it's a load just taken out of it).
     */
    private boolean haul(Turn t) {
        if (!carting && stops.isEmpty()) {
            Access.Destination store = t.here() == null ? null : storeFor(t);
            if (store != null) {
                target = store;
                return go(Step.STORE);
            }
        }
        if (!planned(t)) return false;
        target = stops.peek().at();
        return go(Step.HAUL);
    }

    // ---- the workplace's own store (settlement/Stores) ----

    /** By the first of their workplace's out stores with room for something in hand that it sends on (Logistics.sending), or null. */
    private Access.Destination storeFor(Turn t) {
        if (Stores.out(t.level(), t.data(), t.here()).isEmpty()) return null;
        for (Map.Entry<Item, Integer> e : Logistics.sending(t.level(), t.data(), t.s(), t.here(), t.at(), t.hands().carried()).entrySet()) {
            for (BlockPos store : Stores.into(t.level(), t.data(), t.here(), Planting.id(e.getKey()))) {
                if (skipped(t.level(), store) || Stores.room(t.level(), store, new ItemStack(e.getKey(), e.getValue())) <= 0) continue;
                Access.Destination by = Stores.by(t.level(), store);
                if (by != null) return by;
            }
        }
        return null;
    }

    /** Beside the store: what's in hand to send on goes in, as far as there's room. One that took nothing is left alone a while. */
    private void putAway(Turn t) {
        BlockPos store = target.key();
        Carrier hands = t.hands();
        int before = hands.carriedCount();
        if (t.here() != null) Logistics.sending(t.level(), t.data(), t.s(), t.here(), t.at(), hands.carried()).forEach((item, n) -> {
            if (!Stores.into(t.level(), t.data(), t.here(), Planting.id(item)).contains(store)) return;
            for (ItemStack part : hands.uncarry(item, n)) {
                ItemStack left = Stores.put(t.level(), store, part);
                if (!left.isEmpty()) hands.carry(List.of(left));
            }
        });
        if (hands.carriedCount() < before) {
            laden = false;
            hands.gesture();
        } else {
            skip(t.level(), store, SKIP_TICKS);
        }
    }

    /** To the first of a workplace's out stores holding at least so many items to send on (or full up, with any), to take a load from it. */
    private boolean cart(Turn t, BlockPos work, int atLeast) {
        List<BlockPos> stores = Stores.out(t.level(), t.data(), work);
        if (stores.isEmpty()) return false;
        for (BlockPos store : stores) {
            if (skipped(t.level(), store)) continue;
            Predicate<ItemStack> going = Stores.going(t.level(), t.data(), work, store);
            int held = Stores.held(t.level(), store, going);
            if (held <= 0 || held < atLeast && !Stores.crowded(t.level(), store)) continue;
            Access.Destination by = Stores.by(t.level(), store);
            if (by == null) continue;
            // Anything may be in a workshop's chest: it's left there while the stockpiles have no room, never thrown away.
            if (Workshops.isWorkshop(t.level(), work)
                    && !Logistics.takesAll(t.level(), t.data(), t.s(), work, Stores.peek(t.level(), store, t.hands().room(), going))) {
                skip(t.level(), store, SKIP_TICKS);
                continue;
            }
            target = by;
            cartedFrom = work;
            return go(Step.CART);
        }
        return false;
    }

    /** Off shift with a load to take from the store of the workplace they've just left: so a villager with empty hands is still asked. */
    public boolean leaving(ServerLevel level, ConcordData data) {
        if (leftWork == null) return false;
        List<BlockPos> stores = Stores.out(level, data, leftWork);
        for (BlockPos store : stores) if (Stores.held(level, store, Stores.going(level, data, leftWork, store)) > 0) return true;
        leftWork = null;
        return false;
    }

    /**
     * Whether there's a stop to go to, planning a haul by the workplace's rules if none is under
     * way. False once there's nowhere to go: then the haul is over, and what no stockpile had room
     * for is thrown away.
     */
    private boolean planned(Turn t) {
        if (!stops.isEmpty()) return true;
        long now = t.level().getGameTime();
        if (now < planAfter) return false;
        Logistics.Round round = Logistics.round(t.level(), t.data(), t.s(), workplace(t.level(), t.data(), t.v()), t.at(),
                t.hands().carried(), visited, skipped(t.level()));
        stops.addAll(round.stops());
        if (!stops.isEmpty()) return true;
        if (round.full() && !round.spare().isEmpty()) {
            Logistics.discard(t.hands(), round.spare());
            laden = false;
        } else {
            planAfter = now + SKIP_TICKS;
        }
        visited.clear();
        spilled = false;
        return false;
    }

    /** Beside a stockpile: puts this stop's share in, and plans on past it if something didn't fit. */
    private void deliver(Turn t) {
        Logistics.Stop stop = stops.poll();
        if (stop == null) return;
        int before = t.hands().carriedCount();
        spilled |= Logistics.unload(t.level(), t.hands(), stop) > 0;
        visited.add(stop.store());
        if (t.hands().carriedCount() < before) {
            laden = false;
            t.hands().gesture();
        }
        if (!stops.isEmpty()) return;
        planAfter = 0;
        if (spilled && t.hands().carriedCount() > 0 && planned(t)) return; // on to the stockpiles not yet tried
        visited.clear();
        spilled = false;
    }

    /** A villager with no job and a load: they carry it in by the stockpiles' rules, the nearest first, and that's all. */
    static final class Hauling extends WorkPlan {
        @Override
        public Professions.Profession profession() {
            return null;
        }

        @Override
        protected List<Duty> duties(Turn t) {
            return List.of();
        }
    }
}
