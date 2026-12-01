package dev.concord.entity;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.settlement.Access;
import dev.concord.settlement.Bakehouses;
import dev.concord.settlement.Logistics;
import dev.concord.settlement.Planting;
import dev.concord.settlement.Productivity;
import dev.concord.settlement.Shifts;
import dev.concord.settlement.Stranded;
import dev.concord.block.OvenBlockEntity;
import dev.concord.block.QuernBlockEntity;
import dev.concord.sim.Techs;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.pathfinder.Path;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A baker at work, on foot. With empty hands: to the stockpiles their bakehouse takes from, for
 * wheat for a free quern and the fuel the ovens are short of. The wheat goes into the quern and is
 * milled stood there (quicker with skill), one baker a quern. Of the flour, the share the
 * bakehouse's rules keep goes into an oven with the fuel, where it bakes by itself; the rest, and
 * whatever bread the oven had ready, is carried round the stockpiles the rules send it to. A
 * baker with no quern to work sees to the others' flour and the ovens the same way. When the
 * shift ends what's in the querns and ovens stays there, and what's in the hands is carried to
 * the stockpiles as it is.
 */
public class BakeWorkGoal extends Goal implements Described {
    private static final double REACH = 2.5;
    private static final int REST_TICKS = 100, SKIP_TICKS = 600, WALK_LIMIT = 400;

    private enum Phase { FETCH, QUERN, OVEN, HAUL }

    private final ConcordVillager villager;
    private Phase phase;
    private Access.Destination target;
    /** The quern or oven being walked to or worked at. */
    private BlockPos station;
    /** The quern held for the wheat being fetched. */
    private BlockPos quern;
    private int walking, restUntil, swings;
    /** Flour in hand that's for the ovens; the rest of it leaves. */
    private int toOven;
    /** Whether the visit to a station under way has put anything in or taken anything out. */
    private boolean moved;
    private final ArrayDeque<Bakehouses.Fetch> fetches = new ArrayDeque<>();
    private final ArrayDeque<Logistics.Stop> stops = new ArrayDeque<>();
    private final Set<BlockPos> visited = new HashSet<>();
    private final Map<BlockPos, Integer> skip = new HashMap<>();
    private boolean spilled;
    private int planAfter;
    /** The status to show while there's nothing to do: waiting for a station (waiting_quern, waiting_oven), or null. */
    private String waiting;

    public BakeWorkGoal(ConcordVillager villager) {
        this.villager = villager;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private Optional<ServerLevel> server() {
        return villager.level() instanceof ServerLevel sl ? Optional.of(sl) : Optional.empty();
    }

    private Optional<VillagerRecord> record(ServerLevel level) {
        return villager.recordId().flatMap(id -> ConcordData.get(level.getServer()).villager(id));
    }

    private Optional<Settlement> settlement(ServerLevel level) {
        return record(level).flatMap(v -> ConcordData.get(level.getServer()).settlement(v.settlementId()));
    }

    /** The bakehouse they're on shift at right now, or null. */
    private BlockPos onShiftAt(ServerLevel level) {
        VillagerRecord v = record(level).orElse(null);
        if (v == null || villager.isSleeping() || Stranded.is(v.id())) return null;
        BlockPos w = Shifts.workingAt(level, v);
        return w != null && Bakehouses.isBakehouse(level, w) ? w : null;
    }

    private int holding(Item item) {
        int n = 0;
        for (ItemStack s : villager.carried()) if (s.is(item)) n += s.getCount();
        return n;
    }

    private static Item flour() {
        return Planting.item(Bakehouses.FLOUR);
    }

    private boolean holdingFuel() {
        for (ItemStack s : villager.carried()) if (Bakehouses.burn(s.getItem()) > 0) return true;
        return false;
    }

    private int handsFree() {
        return Math.max(0, Bakehouses.carryLimit() - villager.carriedCount());
    }

    /** Places that couldn't be walked to a while ago. */
    private Set<BlockPos> skipped() {
        Set<BlockPos> out = new HashSet<>();
        skip.forEach((pos, until) -> {
            if (until > villager.tickCount) out.add(pos);
        });
        return out;
    }

    @Override
    public boolean canUse() {
        if (villager.tickCount < restUntil) return false;
        Optional<ServerLevel> sl = server();
        if (sl.isEmpty() || villager.isSleeping()) return false;
        if (choose(sl.get())) return true;
        villager.recordId().ifPresent(id -> Bakehouses.setStatus(id, waiting));
        restUntil = villager.tickCount + REST_TICKS;
        return false;
    }

    /**
     * What to do next, and where. A haul or a fetch under way goes on. On shift: wheat in hand
     * goes to a quern; flour for baking and fuel go to an oven; anything else in hand is carried
     * out. With empty hands: a quern that needs seeing to, an oven with bread to take, and then
     * the stockpiles for more. Off shift, only carrying what's held.
     */
    private boolean choose(ServerLevel level) {
        VillagerRecord v = record(level).orElse(null);
        Settlement s = settlement(level).orElse(null);
        waiting = null;
        if (v == null || s == null) return false;
        ConcordData data = ConcordData.get(level.getServer());
        boolean carrying = villager.carriedCount() > 0;
        if (!carrying) {
            stops.clear();
            visited.clear();
            spilled = false;
        }
        BlockPos house = onShiftAt(level);
        if (house == null) {
            fetches.clear();
            quern = null;
            toOven = 0;
        }
        toOven = Math.min(toOven, holding(flour()));
        BlockPos job = house != null ? house : Bakehouses.of(level, data, v);
        if (job == null) return false; // not a baker: anything they hold is the farm goal's to carry
        if (carrying && !stops.isEmpty() && planned(level, data, s, job)) return go(Phase.HAUL);
        if (house == null) return carrying && planned(level, data, s, job) && go(Phase.HAUL);
        if (!fetches.isEmpty()) {
            target = fetches.peek().at();
            return go(Phase.FETCH);
        }
        quern = null;
        Set<BlockPos> skipped = skipped();
        if (holding(Items.WHEAT) > 0 && !Bakehouses.stations(level, house).querns().isEmpty()) {
            Bakehouses.Place q = Bakehouses.quernFor(level, data, s, house, villager, true, skipped);
            return q == null ? wait("waiting_quern") : at(q, Phase.QUERN);
        }
        if (toOven > 0 || holdingFuel()) {
            Bakehouses.Place o = Bakehouses.ovenFor(level, data, house, villager, toOven > 0, skipped);
            if (o != null) return at(o, Phase.OVEN);
            if (toOven > 0) return wait("waiting_oven");
        }
        if (carrying) return planned(level, data, s, house) && go(Phase.HAUL);
        Bakehouses.Place q = Bakehouses.quernFor(level, data, s, house, villager, false, skipped);
        if (q != null) return at(q, Phase.QUERN);
        Bakehouses.Place o = Bakehouses.ovenWithBread(level, data, s, house, skipped);
        if (o != null) return at(o, Phase.OVEN);
        Bakehouses.Trip trip = Bakehouses.fetch(level, data, s, house, villager, skipped);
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
        villager.recordId().ifPresent(id -> Bakehouses.setStatus(id,
                to == Phase.FETCH ? "fetching" : to == Phase.QUERN ? "milling" : to == Phase.OVEN ? "baking" : "hauling"));
        return true;
    }

    @Override
    public String describe() {
        return target == null || phase == null ? "bake work" : "bake work: " + phase.name().toLowerCase() + " at " + target.key().toShortString();
    }

    @Override
    public boolean canContinueToUse() {
        return target != null;
    }

    @Override
    public void start() {
        walking = 0;
    }

    @Override
    public void stop() {
        target = null;
        villager.recordId().ifPresent(id -> Bakehouses.setStatus(id, waiting));
        villager.getNavigation().stop();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    private boolean near(Access.Destination d) {
        double best = Double.MAX_VALUE;
        for (BlockPos b : d.blocks()) best = Math.min(best, villager.distanceToSqr(b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5));
        return best < REACH * REACH;
    }

    @Override
    public void tick() {
        ServerLevel level = server().orElse(null);
        if (level == null || target == null) return;
        BlockPos look = target.blocks().get(target.blocks().size() - 1);
        villager.getLookControl().setLookAt(look.getX() + 0.5, look.getY() + 0.5, look.getZ() + 0.5);
        if (phase == Phase.QUERN) Bakehouses.hold(level, station, villager);
        if (phase == Phase.FETCH && quern != null) Bakehouses.hold(level, quern, villager);
        if (!near(target)) {
            if (++walking > WALK_LIMIT) {
                giveUp(level);
            } else if (villager.getNavigation().isDone() && Access.canPlan(villager)) {
                Path p = Access.path(villager, target);
                if (p == null) giveUp(level);
                else villager.getNavigation().moveTo(p, 0.6);
            }
            return;
        }
        villager.getNavigation().stop();
        VillagerRecord v = record(level).orElse(null);
        Settlement s = settlement(level).orElse(null);
        if (v == null || s == null) {
            target = null;
            return;
        }
        ConcordData data = ConcordData.get(level.getServer());
        switch (phase) {
            case FETCH -> {
                Bakehouses.Fetch f = fetches.poll();
                int had = holding(flour());
                if (f != null) Bakehouses.pickUp(level, s, villager, f);
                toOven += holding(flour()) - had; // flour fetched is for the ovens
                villager.swing(InteractionHand.MAIN_HAND);
            }
            case QUERN -> {
                BlockPos house = onShiftAt(level);
                QuernBlockEntity q = house == null ? null : Bakehouses.quern(level, station);
                moved = false;
                if (q != null && mill(level, data, s, v, house, q)) return;
                if (q != null && !moved) skip.put(station, villager.tickCount + SKIP_TICKS); // nothing to do there after all
            }
            case OVEN -> {
                OvenBlockEntity o = Bakehouses.oven(level, station);
                moved = false;
                if (o != null) tend(level, data, s, o);
                if (o != null && !moved) skip.put(station, villager.tickCount + SKIP_TICKS);
                villager.swing(InteractionHand.MAIN_HAND);
            }
            case HAUL -> {
                deliver(level, data, s, v);
                if (stops.isEmpty()) { // the haul's over: a breather
                    restUntil = villager.tickCount + REST_TICKS;
                    target = null;
                    return;
                }
            }
        }
        next(level);
    }

    /**
     * At a quern: the wheat in hand goes in, and while there's milling to do the baker stands and
     * turns it (true: staying). Once there isn't, the flour is shared out by the bakehouse's
     * rules and taken: what leaves, and as much of what's to bake as the ovens have room for.
     */
    private boolean mill(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, BlockPos house, QuernBlockEntity q) {
        int wheat = holding(Items.WHEAT);
        if (wheat > 0) moved |= !villager.uncarry(Items.WHEAT, q.put(QuernBlockEntity.WHEAT, new ItemStack(Items.WHEAT, wheat))).isEmpty();
        if (q.milling()) {
            q.work(Techs.skill(v.worked(Bakehouses.BAKER)).multiplier * Productivity.multiplier(v), v.name());
            if (++swings % 20 == 0) villager.swing(InteractionHand.MAIN_HAND);
            return true;
        }
        Bakehouses.Stations st = Bakehouses.stations(level, house);
        int fresh = q.unsorted();
        if (fresh > 0) {
            q.sort(fresh, (int) Math.min(fresh, Logistics.toBake(level, data, s, house, fresh, !st.ovens().isEmpty())));
            moved = true;
        }
        if (q.leaving() > 0 && handsFree() > 0 && Bakehouses.sells(level, data, s, house, flour())) {
            villager.carry(List.of(q.takeLeaving(handsFree())));
            moved = true;
        }
        int room = Math.min(handsFree(), Bakehouses.ovenRoom(level, st) - toOven);
        if (q.baking() > 0 && room > 0) {
            ItemStack out = q.takeBaking(room);
            toOven += out.getCount();
            villager.carry(List.of(out));
            moved = true;
        }
        villager.swing(InteractionHand.MAIN_HAND);
        return false;
    }

    /**
     * At an oven: the flour for baking goes in, then fuel (the longest-burning first; a weaker
     * fuel in a short oven is taken out for it), and the bread comes out, if the stockpiles would
     * take it.
     */
    private void tend(ServerLevel level, ConcordData data, Settlement s, OvenBlockEntity o) {
        if (toOven > 0) {
            int in = o.put(OvenBlockEntity.FLOUR, new ItemStack(flour(), Math.min(toOven, holding(flour()))));
            villager.uncarry(flour(), in);
            toOven -= in;
            moved |= in > 0;
        }
        Map<Item, Integer> fuels = new HashMap<>();
        for (ItemStack it : villager.carried()) if (Bakehouses.burn(it.getItem()) > 0) fuels.merge(it.getItem(), it.getCount(), Integer::sum);
        List<Item> order = new ArrayList<>(fuels.keySet());
        order.sort((a, b) -> Integer.compare(Bakehouses.burn(b), Bakehouses.burn(a)));
        for (Item fuel : order) {
            ItemStack mine = new ItemStack(fuel, fuels.get(fuel));
            if (!Bakehouses.fuels(o, mine)) continue;
            ItemStack in = o.stack(OvenBlockEntity.FUEL);
            if (!in.isEmpty() && !in.is(fuel)) {
                if (in.getCount() > handsFree() + mine.getCount()) continue;
                villager.carry(List.of(o.take(OvenBlockEntity.FUEL, in.getCount())));
            }
            moved |= !villager.uncarry(fuel, o.put(OvenBlockEntity.FUEL, mine)).isEmpty();
        }
        BlockPos house = onShiftAt(level);
        if (house != null && o.count(OvenBlockEntity.BREAD) > 0 && handsFree() > 0
                && Bakehouses.sells(level, data, s, house, Planting.item(Bakehouses.BREAD))) {
            villager.carry(List.of(o.take(OvenBlockEntity.BREAD, handsFree())));
            moved = true;
        }
    }

    /** A walk that can't be made: the place is left alone for a while, and a stop there is dropped. */
    private void giveUp(ServerLevel level) {
        skip.put(target.key(), villager.tickCount + SKIP_TICKS);
        if (phase == Phase.HAUL) stops.poll();
        if (phase == Phase.FETCH) fetches.poll();
        if (phase == Phase.QUERN || phase == Phase.OVEN) restUntil = villager.tickCount + REST_TICKS;
        next(level);
    }

    /** Picks the next thing to walk to, or ends the goal (target null) if there's nothing. */
    private void next(ServerLevel level) {
        walking = 0;
        villager.getNavigation().stop();
        if (villager.tickCount < restUntil || !choose(level)) {
            target = null;
            restUntil = Math.max(restUntil, villager.tickCount + REST_TICKS);
        }
    }

    /**
     * The next stop of the haul, planning one from what they hold if none is under way. False once
     * there's nowhere to go: then the haul is over, and what no stockpile had room for is thrown away.
     */
    private boolean planned(ServerLevel level, ConcordData data, Settlement s, BlockPos house) {
        if (stops.isEmpty()) {
            if (villager.tickCount < planAfter) return false;
            Set<BlockPos> blocked = new HashSet<>();
            skip.forEach((pos, until) -> {
                if (until > villager.tickCount) blocked.add(pos);
            });
            Logistics.Round round = Logistics.round(level, data, s, house, villager.blockPosition(), villager.carried(), visited, blocked);
            stops.addAll(round.stops());
            if (stops.isEmpty()) {
                if (round.full() && !round.spare().isEmpty()) Logistics.discard(villager, round.spare());
                else planAfter = villager.tickCount + SKIP_TICKS;
                visited.clear();
                spilled = false;
                return false;
            }
        }
        target = stops.peek().at();
        return true;
    }

    /** Beside a stockpile: puts this stop's share in, and plans on past it if something didn't fit. */
    private void deliver(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v) {
        Logistics.Stop stop = stops.poll();
        if (stop == null) return;
        int before = villager.carriedCount();
        spilled |= Logistics.unload(level, villager, stop) > 0;
        visited.add(stop.store());
        if (villager.carriedCount() < before) villager.swing(InteractionHand.MAIN_HAND);
        if (!stops.isEmpty()) return;
        planAfter = 0;
        if (spilled && villager.carriedCount() > 0 && planned(level, data, s, Bakehouses.of(level, data, v))) return;
        visited.clear();
        spilled = false;
    }
}
