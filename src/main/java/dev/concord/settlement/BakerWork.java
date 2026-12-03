package dev.concord.settlement;

import dev.concord.block.OvenBlockEntity;
import dev.concord.block.QuernBlockEntity;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Techs;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a baker does, step by step, the same with a body or without. With empty hands: to the
 * stockpiles their bakehouse takes from, for wheat for a free quern and the fuel the ovens are
 * short of. The wheat goes into the quern and is milled stood there (quicker with skill), one
 * baker a quern. Of the flour, the share the bakehouse's rules keep goes into an oven with the
 * fuel, where it bakes by itself; the rest, and whatever bread the oven had ready, is carried
 * round the stockpiles the rules send it to. A baker with no quern to work sees to the others'
 * flour and the ovens the same way. When the shift ends what's in the querns and ovens stays
 * there, and what's in the hands is carried to the stockpiles as it is.
 *
 * <p>It picks a place to go ({@link #target}); whoever runs it gets the baker there (a body walks,
 * Unseen charges the walk's time) and then calls {@link #arrive}.
 */
public final class BakerWork {
    /** A breather after a haul, or with nothing to do; how long a place that couldn't be used is left alone (ticks). */
    public static final int REST_TICKS = 100, SKIP_TICKS = 600;

    public enum Phase { FETCH, QUERN, OVEN, HAUL }

    private Phase phase;
    private Access.Destination target;
    /** The quern or oven being walked to or worked at. */
    private BlockPos station;
    /** The quern held for the wheat being fetched. */
    private BlockPos quern;
    /** Flour in hand that's for the ovens; the rest of it leaves. */
    private int toOven;
    /** Whether the visit to a station under way has put anything in or taken anything out. */
    private boolean moved;
    private final ArrayDeque<Bakehouses.Fetch> fetches = new ArrayDeque<>();
    private final ArrayDeque<Logistics.Stop> stops = new ArrayDeque<>();
    /** Stops for flour in hand that a quern's sharing out already sent somewhere: walked as they are, never planned again. */
    private final List<Logistics.Stop> bound = new ArrayList<>();
    private final Set<BlockPos> visited = new HashSet<>();
    /** Places that couldn't be walked to or used, and until when (game time) they're left alone. */
    private final Map<BlockPos, Long> skip = new HashMap<>();
    private boolean spilled;
    private long planAfter, restUntil;
    private int swings;
    /** The status to show while there's nothing to do: waiting for a station (waiting_quern, waiting_oven), or null. */
    private String waiting;

    public Access.Destination target() {
        return target;
    }

    public Phase phase() {
        return phase;
    }

    public boolean resting(ServerLevel level) {
        return level.getGameTime() < restUntil;
    }

    public void rest(ServerLevel level) {
        restUntil = Math.max(restUntil, level.getGameTime() + REST_TICKS);
    }

    /** The bakehouse they're on shift at right now, or null. */
    private static BlockPos onShiftAt(ServerLevel level, VillagerRecord v) {
        BlockPos w = Shifts.workingAt(level, v);
        return w != null && Bakehouses.isBakehouse(level, w) ? w : null;
    }

    private static int holding(Carrier hands, Item item) {
        int n = 0;
        for (ItemStack s : hands.carried()) if (s.is(item)) n += s.getCount();
        return n;
    }

    private static Item flour() {
        return Planting.item(Bakehouses.FLOUR);
    }

    private static boolean holdingFuel(Carrier hands) {
        for (ItemStack s : hands.carried()) if (Bakehouses.burn(s.getItem()) > 0) return true;
        return false;
    }

    private static int handsFree(Carrier hands) {
        return Math.max(0, Bakehouses.carryLimit() - hands.carriedCount());
    }

    /** Places left alone for now. */
    private Set<BlockPos> skipped(ServerLevel level) {
        long now = level.getGameTime();
        Set<BlockPos> out = new HashSet<>();
        skip.forEach((pos, until) -> {
            if (until > now) out.add(pos);
        });
        skip.values().removeIf(until -> until <= now);
        return out;
    }

    /** Keeps hold of the quern being worked at or fetched for. Call it every tick (a body) or every step (without one). */
    public void renew(ServerLevel level, Carrier hands) {
        if (target == null) return;
        if (phase == Phase.QUERN) Bakehouses.hold(level, station, hands);
        if (phase == Phase.FETCH && quern != null) Bakehouses.hold(level, quern, hands);
    }

    /**
     * What to do next, and where (false: nothing, and the status says what they wait for). A haul
     * or a fetch under way goes on. On shift: wheat in hand goes to a quern; flour for baking and
     * fuel go to an oven; anything else in hand is carried out. With empty hands: a quern that
     * needs seeing to, an oven with bread to take, and then the stockpiles for more. Off shift,
     * only carrying what's held.
     */
    public boolean choose(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        target = null;
        boolean ok = resting(level) ? false : pick(level, data, s, v, hands, at);
        if (!ok) target = null;
        Bakehouses.setStatus(v.id(), ok ? status(phase) : waiting);
        return ok;
    }

    private static String status(Phase p) {
        return p == Phase.FETCH ? "fetching" : p == Phase.QUERN ? "milling" : p == Phase.OVEN ? "baking" : "hauling";
    }

    private boolean pick(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        waiting = null;
        boolean carrying = hands.carriedCount() > 0;
        if (!carrying) {
            stops.clear();
            bound.clear();
            visited.clear();
            spilled = false;
        }
        BlockPos house = onShiftAt(level, v);
        if (house == null) {
            fetches.clear();
            quern = null;
            toOven = 0;
        }
        toOven = Math.min(toOven, holding(hands, flour()));
        BlockPos job = house != null ? house : Bakehouses.of(level, data, v);
        if (job == null) return false; // not a baker: anything they hold is the farm work's to carry
        if (carrying && !stops.isEmpty() && planned(level, data, s, job, hands, at)) return go(Phase.HAUL);
        if (house == null) return carrying && planned(level, data, s, job, hands, at) && go(Phase.HAUL);
        if (!fetches.isEmpty()) {
            target = fetches.peek().at();
            return go(Phase.FETCH);
        }
        quern = null;
        Set<BlockPos> skipped = skipped(level);
        if (holding(hands, Items.WHEAT) > 0 && !Bakehouses.stations(level, house).querns().isEmpty()) {
            Bakehouses.Place q = Bakehouses.quernFor(level, data, s, house, hands, at, true, skipped);
            return q == null ? wait("waiting_quern") : at(q, Phase.QUERN);
        }
        if (toOven > 0 || holdingFuel(hands)) {
            Bakehouses.Place o = Bakehouses.ovenFor(level, data, house, hands, at, toOven > 0, skipped);
            if (o != null) return at(o, Phase.OVEN);
            if (toOven > 0) return wait("waiting_oven");
        }
        if (carrying) return planned(level, data, s, house, hands, at) && go(Phase.HAUL);
        Bakehouses.Place q = Bakehouses.quernFor(level, data, s, house, hands, at, false, skipped);
        if (q != null) return at(q, Phase.QUERN);
        Bakehouses.Place o = Bakehouses.ovenWithBread(level, data, s, house, skipped);
        if (o != null) return at(o, Phase.OVEN);
        Bakehouses.Trip trip = Bakehouses.fetch(level, data, s, house, hands, at, skipped);
        if (trip.stops().isEmpty()) return wait(trip.why());
        fetches.addAll(trip.stops());
        quern = trip.quern();
        target = fetches.peek().at();
        return go(Phase.FETCH);
    }

    private boolean at(Bakehouses.Place place, Phase to) {
        station = place.pos();
        target = place.at();
        return go(to);
    }

    /** Every station of the kind is taken, full or out of reach: nothing to do but wait for one. */
    private boolean wait(String status) {
        waiting = status;
        return false;
    }

    private boolean go(Phase to) {
        phase = to;
        return true;
    }

    /** Stops: what they were doing is dropped, and the status says what they'd wait for. */
    public void stop(VillagerRecord v) {
        target = null;
        Bakehouses.setStatus(v.id(), waiting);
    }

    public String describe() {
        return target == null || phase == null ? "bake work" : "bake work: " + phase.name().toLowerCase() + " at " + target.key().toShortString();
    }

    /**
     * At the target, with up to ticks of time there. Returns the ticks used staying on (milling),
     * or 0 when the visit's done: then the next target is picked (null: none, for now).
     */
    public double arrive(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, double ticks) {
        switch (phase) {
            case FETCH -> {
                Bakehouses.Fetch f = fetches.poll();
                int had = holding(hands, flour());
                if (f != null) Bakehouses.pickUp(level, s, hands, f);
                toOven += holding(hands, flour()) - had; // flour fetched is for the ovens
                hands.gesture();
            }
            case QUERN -> {
                BlockPos house = onShiftAt(level, v);
                QuernBlockEntity q = house == null ? null : Bakehouses.quern(level, station);
                moved = false;
                if (q != null) {
                    double used = mill(level, data, s, v, house, q, hands, ticks);
                    if (used > 0) return used;
                    if (!moved) skip.put(station, level.getGameTime() + SKIP_TICKS); // nothing to do there after all
                }
            }
            case OVEN -> {
                OvenBlockEntity o = Bakehouses.oven(level, station);
                moved = false;
                if (o != null) tend(level, data, s, v, o, hands);
                if (o != null && !moved) skip.put(station, level.getGameTime() + SKIP_TICKS);
                hands.gesture();
            }
            case HAUL -> {
                deliver(level, data, s, v, hands, at);
                if (stops.isEmpty()) { // the haul's over: a breather
                    rest(level);
                    stop(v);
                    return 0;
                }
            }
        }
        next(level, data, s, v, hands, at);
        return 0;
    }

    /** A walk that can't be made: the place is left alone for a while, and a stop there is dropped. */
    public void giveUp(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        if (target != null) skip.put(target.key(), level.getGameTime() + SKIP_TICKS);
        if (phase == Phase.HAUL) stops.poll();
        if (phase == Phase.FETCH) fetches.poll();
        if (phase == Phase.QUERN || phase == Phase.OVEN) rest(level);
        next(level, data, s, v, hands, at);
    }

    /** Picks the next thing to go to, or stops (target null) for a breather if there's nothing. */
    private void next(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        if (!choose(level, data, s, v, hands, at)) {
            target = null;
            rest(level);
        }
    }

    /**
     * At a quern: the wheat in hand goes in, and while there's milling to do the baker stands and
     * turns it (the ticks used: staying). Once there isn't, the flour is shared out by the
     * bakehouse's rules, once: what they keep stays to bake, what leaves is taken with the stops it's
     * for, and of what's to bake as much is taken as the ovens have room for.
     */
    private double mill(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, BlockPos house, QuernBlockEntity q,
                        Carrier hands, double ticks) {
        int wheat = holding(hands, Items.WHEAT);
        if (wheat > 0) moved |= !hands.uncarry(Items.WHEAT, q.put(QuernBlockEntity.WHEAT, new ItemStack(Items.WHEAT, wheat))).isEmpty();
        if (q.milling() && !q.powered() && ticks > 0) {
            q.work(ticks * Techs.skill(v.worked(dev.concord.sim.Professions.BAKER.work().id())).multiplier * Productivity.multiplier(v), v.name());
            if (++swings % 20 == 0) hands.gesture();
            return ticks;
        }
        Bakehouses.Stations st = Bakehouses.stations(level, house);
        int fresh = q.unsorted();
        if (fresh > 0) {
            Logistics.Shared out = Logistics.share(level, data, s, house, station, flour(), fresh, handsFree(hands),
                    !st.ovens().isEmpty(), skipped(level));
            if (out.kept() > 0) {
                q.keep(out.kept());
                moved = true;
            }
            int leaves = Logistics.leaving(out.round());
            if (leaves > 0) {
                hands.carry(List.of(q.takeFresh(leaves)));
                bound.addAll(out.round().stops());
                // What no rule takes is thrown away, as on any haul; with nowhere to send any of it, it waits in the quern.
                if (out.round().full()) for (int n : out.round().spare().values()) q.takeFresh(n);
                moved = true;
            }
        }
        int room = Math.min(handsFree(hands), Bakehouses.ovenRoom(level, st) - toOven);
        if (q.baking() > 0 && room > 0) {
            ItemStack out = q.takeBaking(room);
            toOven += out.getCount();
            hands.carry(List.of(out));
            moved = true;
        }
        hands.gesture();
        return 0;
    }

    /**
     * At an oven: the flour for baking goes in, then fuel (the longest-burning first; a weaker
     * fuel in a short oven is taken out for it), and the bread comes out, if the stockpiles would
     * take it.
     */
    private void tend(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, OvenBlockEntity o, Carrier hands) {
        if (toOven > 0) {
            int in = o.put(OvenBlockEntity.FLOUR, new ItemStack(flour(), Math.min(toOven, holding(hands, flour()))));
            hands.uncarry(flour(), in);
            toOven -= in;
            moved |= in > 0;
        }
        Map<Item, Integer> fuels = new HashMap<>();
        for (ItemStack it : hands.carried()) if (Bakehouses.burn(it.getItem()) > 0) fuels.merge(it.getItem(), it.getCount(), Integer::sum);
        List<Item> order = new ArrayList<>(fuels.keySet());
        order.sort((a, b) -> Integer.compare(Bakehouses.burn(b), Bakehouses.burn(a)));
        for (Item fuel : order) {
            ItemStack mine = new ItemStack(fuel, fuels.get(fuel));
            if (!Bakehouses.fuels(o, mine)) continue;
            ItemStack in = o.stack(OvenBlockEntity.FUEL);
            if (!in.isEmpty() && !in.is(fuel)) {
                if (in.getCount() > handsFree(hands) + mine.getCount()) continue;
                hands.carry(List.of(o.take(OvenBlockEntity.FUEL, in.getCount())));
            }
            moved |= !hands.uncarry(fuel, o.put(OvenBlockEntity.FUEL, mine)).isEmpty();
        }
        BlockPos house = onShiftAt(level, v);
        if (house != null && o.count(OvenBlockEntity.BREAD) > 0 && handsFree(hands) > 0
                && Bakehouses.sells(level, data, s, house, Planting.item(Bakehouses.BREAD))) {
            hands.carry(List.of(o.take(OvenBlockEntity.BREAD, handsFree(hands))));
            moved = true;
        }
    }

    /**
     * The next stop of the haul, planning one from what they hold if none is under way. False once
     * there's nowhere to go: then the haul is over, and what no stockpile had room for is thrown away.
     */
    private boolean planned(ServerLevel level, ConcordData data, Settlement s, BlockPos house, Carrier hands, BlockPos at) {
        if (stops.isEmpty()) {
            if (bound.isEmpty() && level.getGameTime() < planAfter) return false;
            Logistics.Round round = Logistics.round(level, data, s, house, at, unbound(hands), visited, skipped(level));
            stops.addAll(bound);
            bound.clear();
            for (Logistics.Stop stop : round.stops()) {
                Logistics.Stop same = null;
                for (Logistics.Stop had : stops) if (had.store().equals(stop.store())) same = had;
                if (same == null) stops.add(stop);
                else for (Map.Entry<Item, Integer> e : stop.goods().entrySet()) same.goods().merge(e.getKey(), e.getValue(), Integer::sum);
            }
            if (stops.isEmpty()) {
                if (round.full() && !round.spare().isEmpty()) Logistics.discard(hands, round.spare());
                else planAfter = level.getGameTime() + SKIP_TICKS;
                visited.clear();
                spilled = false;
                return false;
            }
        }
        target = stops.peek().at();
        return true;
    }

    /** What they hold that has no stop yet: all of it but the flour a quern's sharing out sent somewhere. */
    private List<ItemStack> unbound(Carrier hands) {
        Map<Item, Integer> spoken = new HashMap<>();
        for (Logistics.Stop stop : bound) stop.goods().forEach((item, n) -> spoken.merge(item, n, Integer::sum));
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack it : hands.carried()) {
            int skip = Math.min(it.getCount(), spoken.getOrDefault(it.getItem(), 0));
            if (skip > 0) spoken.merge(it.getItem(), -skip, Integer::sum);
            if (it.getCount() > skip) out.add(it.copyWithCount(it.getCount() - skip));
        }
        return out;
    }

    /** Beside a stockpile: puts this stop's share in, and plans on past it if something didn't fit. */
    private void deliver(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        Logistics.Stop stop = stops.poll();
        if (stop == null) return;
        int before = hands.carriedCount();
        spilled |= Logistics.unload(level, hands, stop) > 0;
        visited.add(stop.store());
        if (hands.carriedCount() < before) hands.gesture();
        if (!stops.isEmpty()) return;
        planAfter = 0;
        BlockPos job = Bakehouses.of(level, data, v);
        if (spilled && hands.carriedCount() > 0 && job != null && planned(level, data, s, job, hands, at)) return;
        visited.clear();
        spilled = false;
    }
}
