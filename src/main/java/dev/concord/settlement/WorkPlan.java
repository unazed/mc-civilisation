package dev.concord.settlement;

import net.minecraft.world.item.ItemStack;
import java.util.List;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Professions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * One villager's work, step by step, the same with a body (entity.WorkGoal walks it) or without
 * (Unseen runs it, walks costed from their paths). Each profession worked at a structure has a plan
 * of its own for what's done on shift (FarmerWork, MinerWork, WorkshopWork: where to go next, and
 * what's done there); this is what they share.
 *
 * <p>A plan picks a place to go ({@link #choose}); whoever runs it gets the villager there and then
 * calls {@link #arrive}, which does what's done there and picks the next place (or keeps them there,
 * the ticks used: tending, digging, turning a quern). A walk that can't be made ({@link #giveUp})
 * leaves the place alone a while. With nothing to do they take a breather.
 *
 * <p>Hauling is every plan's: what they carry goes round the stockpiles a haul plan names
 * (Logistics#round) by their workplace's rules, one stop after another, and a haul once begun runs
 * to its end; what no stockpile has room for is thrown away. Off shift a plan only hauls. A villager
 * with no job and a load follows {@link Hauling}, which only hauls.
 */
public abstract class WorkPlan {
    /** A breather after a haul or with nothing to do; how long a place that couldn't be used is left alone (ticks). */
    public static final int REST_TICKS = 100, SKIP_TICKS = 600;

    /** What they're on their way to do: HAUL, and STORE and CART (to their workplace's own store, settlement/Stores), are every plan's; the rest one profession's. */
    public enum Step { HAUL, STORE, CART, HARVEST, TEND, DIG, FETCH, TAKE, PUT, WORK }

    /** What a profession's {@link #work} returns besides ticks used: the visit's done (on to the next), or done with a breather. */
    protected static final double NEXT = 0, BREATHER = -1;

    protected Step step;
    protected Access.Destination target;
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
    /** What they're waiting for when there's nothing to do (a status; null: just waiting). */
    private String waiting;

    // ---- the professions worked through a plan ----

    /** What a worker's time on shift adds to their workplace's day (Economy). */
    private interface Accrual {
        void add(MinecraftServer server, Settlement s, VillagerRecord v, BlockPos at, long ticks);
    }

    private record Trade(Supplier<WorkPlan> plan, Accrual accrue) {
    }

    private static final Map<Professions.Profession, Trade> TRADES = Map.of(
            Professions.FARMER, new Trade(FarmerWork::new, Economy::farmWork),
            Professions.MINER, new Trade(MinerWork::new, Economy::mineWork),
            Professions.WORKSHOP, new Trade(WorkshopWork::new, Economy::workshopWork),
            Professions.FORESTER, new Trade(ForesterWork::new, Economy::forestWork),
            Professions.COLLIER, new Trade(CollierWork::new, Economy::clampWork),
            Professions.STILLMAN, new Trade(StillmanWork::new, Economy::stillWork));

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
     * a new one (the old one stopped). A villager with no job and a load hauls it; with neither, null.
     */
    public static WorkPlan follow(WorkPlan now, ServerLevel level, ConcordData data, VillagerRecord v, Carrier hands) {
        Professions.Profession p = professionOf(level, data, v);
        boolean none = p == null && hands.carriedCount() == 0;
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

    // ---- a profession's part ----

    /** The profession this plan is for (null: none, only hauling). */
    public abstract Professions.Profession profession();

    /** On shift at their workplace (here): picks what to do next, setting the step and target. False: nothing for now. */
    protected abstract boolean pickAt(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, BlockPos here);

    /** At the target of a step that isn't a haul, with up to ticks of time there: the ticks used staying on, NEXT or BREATHER. */
    protected abstract double work(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, double ticks);

    /** What a step that isn't a haul is called on the screens (a lang key's last part). */
    protected abstract String doing(ServerLevel level);

    /** Whatever's under way that isn't a haul is let go (a task's claims, say). */
    protected void drop(VillagerRecord v) {
    }

    /** A walk to the target couldn't be made: anything of the profession's own to let go of. */
    protected void gaveUp(ServerLevel level, VillagerRecord v) {
    }

    /** Their hands are empty, or some of the load has gone. */
    protected void unloaded() {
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

    // ---- the shared steps ----

    public Access.Destination target() {
        return target;
    }

    public Step step() {
        return step;
    }

    public boolean hauling() {
        return step == Step.HAUL || step == Step.STORE || step == Step.CART;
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

    protected boolean go(Step to) {
        step = to;
        return true;
    }

    protected boolean wait(String why) {
        waiting = why;
        return false;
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

    /** What to do next, and where (false: nothing for now, and the status says what they wait for). */
    public final boolean choose(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        target = null;
        boolean ok = !resting(level) && pick(level, data, s, v, hands, at);
        if (!ok) {
            target = null;
            drop(v);
        }
        setStatus(v.id(), ok ? (hauling() ? "hauling" : doing(level)) : waiting);
        return ok;
    }

    private boolean pick(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        waiting = null;
        if (hands.carriedCount() == 0) {
            stops.clear();
            visited.clear();
            spilled = false;
            unloaded();
        }
        BlockPos here = onShiftAt(level, v);
        if (hands.carriedCount() == 0) carting = false;
        if (here != null) {
            leftWork = here;
            if (carting) return haul(level, data, s, v, hands, at);
            // Their workplace's own store holds a load: it's carted on before anything else is made.
            if (hands.carriedCount() == 0 && cart(level, data, here, Carrier.limit())) return true;
            return pickAt(level, data, s, v, hands, at, here);
        }
        drop(v);
        if (hands.carriedCount() > 0) return haul(level, data, s, v, hands, at); // off shift: carrying in what's in hand
        // Leaving work: one load of what's in its store goes with them.
        BlockPos left = leftWork;
        leftWork = null;
        return left != null && cart(level, data, left, 1);
    }

    /**
     * At the target, with up to ticks of time there. Returns the ticks used staying on, or 0 when
     * the visit's done: then the next target is picked (null: none, for now).
     */
    public final double arrive(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, double ticks) {
        if (target == null || step == null) return 0;
        if (step == Step.HAUL) {
            deliver(level, data, s, v, hands, at);
            if (stops.isEmpty() && restsAfterHaul()) { // the haul's over: a breather
                rest(level);
                stop(v);
                return 0;
            }
        } else if (step == Step.STORE) {
            putAway(level, data, s, v, hands, at);
        } else if (step == Step.CART) {
            hands.carry(Stores.take(level, target.key(), hands.room()));
            carting = hands.carriedCount() > 0;
            if (carting) hands.gesture();
        } else {
            double used = work(level, data, s, v, hands, at, ticks);
            if (used > 0) return used;
            if (used == BREATHER) {
                rest(level);
                stop(v);
                return 0;
            }
        }
        next(level, data, s, v, hands, at);
        return 0;
    }

    /** A walk that can't be made: the place is left alone for a while (a stockpile drops out of the haul). */
    public final void giveUp(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        if (target != null) skip(level, target.key(), SKIP_TICKS);
        if (step == Step.HAUL) stops.poll();
        gaveUp(level, v);
        next(level, data, s, v, hands, at);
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
        return name + ": " + (hauling() ? "hauling" : doing(level)) + " at " + target.key().toShortString();
    }

    /** Picks the next thing to go to, or stops (target null) for a breather if there's nothing. */
    private void next(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        if (!choose(level, data, s, v, hands, at)) {
            target = null;
            rest(level);
        }
    }

    // ---- hauling ----

    /** Goes on with the haul under way, if there is one. */
    protected boolean haulOn(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        return !stops.isEmpty() && hands.carriedCount() > 0 && haul(level, data, s, v, hands, at);
    }

    /**
     * To the haul's next stop, planning one from what's in hand if none is under way. False once
     * there's nowhere to go. On shift at a workplace with a store of its own that has room, what's
     * in hand goes there instead (unless it's a load just taken out of it).
     */
    protected boolean haul(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        if (!carting && stops.isEmpty()) {
            BlockPos here = onShiftAt(level, v);
            Access.Destination store = here == null ? null : storeFor(level, data, s, hands, here, at);
            if (store != null) {
                target = store;
                return go(Step.STORE);
            }
        }
        if (!planned(level, data, s, v, hands, at)) return false;
        target = stops.peek().at();
        return go(Step.HAUL);
    }

    // ---- the workplace's own store (settlement/Stores) ----

    /** By the first of a workplace's out stores with room for something in hand that it sends on (Logistics.sending), or null. */
    private Access.Destination storeFor(ServerLevel level, ConcordData data, Settlement s, Carrier hands, BlockPos here, BlockPos at) {
        List<BlockPos> stores = Stores.out(level, data, here);
        if (stores.isEmpty()) return null;
        Map<net.minecraft.world.item.Item, Integer> sending = Logistics.sending(level, data, s, here, at, hands.carried());
        for (BlockPos store : stores) {
            if (skipped(level, store)) continue;
            for (Map.Entry<net.minecraft.world.item.Item, Integer> e : sending.entrySet()) {
                if (Stores.room(level, store, new ItemStack(e.getKey(), e.getValue())) <= 0) continue;
                Access.Destination by = Stores.by(level, store);
                if (by != null) return by;
                break;
            }
        }
        return null;
    }

    /** Beside the store: what's in hand to send on goes in, as far as there's room. One that took nothing is left alone a while. */
    private void putAway(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        BlockPos here = onShiftAt(level, v), store = target.key();
        int before = hands.carriedCount();
        if (here != null) Logistics.sending(level, data, s, here, at, hands.carried()).forEach((item, n) -> {
            for (ItemStack part : hands.uncarry(item, n)) {
                ItemStack left = Stores.put(level, store, part);
                if (!left.isEmpty()) hands.carry(List.of(left));
            }
        });
        if (hands.carriedCount() < before) {
            unloaded();
            hands.gesture();
        } else {
            skip(level, store, SKIP_TICKS);
        }
    }

    /** To the first of a workplace's out stores holding at least so many items, to take a load from it. */
    private boolean cart(ServerLevel level, ConcordData data, BlockPos work, int atLeast) {
        for (BlockPos store : Stores.out(level, data, work)) {
            if (skipped(level, store) || Stores.held(level, store) < atLeast) continue;
            Access.Destination by = Stores.by(level, store);
            if (by == null) continue;
            target = by;
            return go(Step.CART);
        }
        return false;
    }

    /** Off shift with a load to take from the store of the workplace they've just left: so a villager with empty hands is still asked. */
    public boolean leaving(ServerLevel level, ConcordData data) {
        if (leftWork == null) return false;
        for (BlockPos store : Stores.out(level, data, leftWork)) if (Stores.held(level, store) > 0) return true;
        leftWork = null;
        return false;
    }

    /**
     * Whether there's a stop to go to, planning a haul by the workplace's rules if none is under
     * way. False once there's nowhere to go: then the haul is over, and what no stockpile had room
     * for is thrown away.
     */
    private boolean planned(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        if (!stops.isEmpty()) return true;
        long now = level.getGameTime();
        if (now < planAfter) return false;
        Logistics.Round round = Logistics.round(level, data, s, workplace(level, data, v), at, hands.carried(), visited, skipped(level));
        stops.addAll(round.stops());
        if (!stops.isEmpty()) return true;
        if (round.full() && !round.spare().isEmpty()) {
            Logistics.discard(hands, round.spare());
            unloaded();
        } else {
            planAfter = now + SKIP_TICKS;
        }
        visited.clear();
        spilled = false;
        return false;
    }

    /** Beside a stockpile: puts this stop's share in, and plans on past it if something didn't fit. */
    private void deliver(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        Logistics.Stop stop = stops.poll();
        if (stop == null) return;
        int before = hands.carriedCount();
        spilled |= Logistics.unload(level, hands, stop) > 0;
        visited.add(stop.store());
        if (hands.carriedCount() < before) {
            unloaded();
            hands.gesture();
        }
        if (!stops.isEmpty()) return;
        planAfter = 0;
        if (spilled && hands.carriedCount() > 0 && planned(level, data, s, v, hands, at)) return; // on to the stockpiles not yet tried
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
        protected boolean pickAt(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, BlockPos here) {
            return false;
        }

        @Override
        protected double work(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, double ticks) {
            return NEXT;
        }

        @Override
        protected String doing(ServerLevel level) {
            return "hauling";
        }
    }
}
