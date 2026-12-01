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
import dev.concord.sim.Baking;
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
 * A baker works a batch through, on foot: to the stockpiles their bakehouse takes from for wheat
 * (or flour) and fuel, to a quern to mill, to an oven to bake the share the bakehouse keeps, then
 * round the stockpiles its rules send the flour and bread to. Milling and baking take the work's
 * time, stood at the station, quicker with skill. One baker holds a station at a time. Off shift,
 * whatever they're holding is carried to the stockpiles as it is.
 */
public class BakeWorkGoal extends Goal implements Described {
    private static final double REACH = 2.5;
    private static final int REST_TICKS = 100, SKIP_TICKS = 600, WALK_LIMIT = 400;

    private enum Phase { FETCH, MILL, BAKE, HAUL }

    private final ConcordVillager villager;
    private Phase phase;
    private Access.Destination target;
    private int walking, restUntil;
    /** Work done at the station so far, and what the job there takes (ticks). */
    private double done, needed;
    /** Loaves the bake under way makes. */
    private long loaves;
    /** This batch's flour has had its share baked (or there was nothing to bake it with): what's left leaves as flour. */
    private boolean baked;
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

    /** Burn they could give an oven: its heat, and the fuel in their hands. */
    private long burn(ServerLevel level, BlockPos house) {
        long burn = ConcordData.get(level.getServer()).heat(dev.concord.settlement.SettlementService.dimensionId(level), house);
        for (ItemStack s : villager.carried()) burn += (long) Bakehouses.burn(s.getItem()) * s.getCount();
        return burn;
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
     * What to do next, and where: a haul or a fetch under way first; then, on shift, the batch in
     * hand (mill its wheat, bake its flour's share), then carry what's made, then fetch another.
     * Off shift, only carrying what's held.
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
            baked = false;
        }
        BlockPos house = onShiftAt(level);
        if (house == null) fetches.clear();
        BlockPos job = house != null ? house : Bakehouses.of(level, data, v);
        if (job == null) return false; // not a baker: anything they hold is the farm goal's to carry
        if (carrying && !stops.isEmpty() && planned(level, data, s, job)) return go(Phase.HAUL);
        if (house != null && !fetches.isEmpty()) {
            target = fetches.peek().at();
            return go(Phase.FETCH);
        }
        if (house != null) {
            Bakehouses.Stations st = Bakehouses.stations(level, house);
            int wheat = holding(Items.WHEAT), flour = holding(flour());
            if (wheat > 0 && !st.querns().isEmpty()) {
                target = Bakehouses.station(level, data, house, true, villager);
                if (target == null) return wait("waiting_quern");
                needed = wheat * Baking.STANDARD.millTicks();
                return go(Phase.MILL);
            }
            if (flour > 0 && !baked) {
                Baking.Rules r = Baking.STANDARD;
                long keep = Logistics.toBake(level, data, s, house, flour, !st.ovens().isEmpty());
                loaves = Math.min(Math.min(keep, flour) / r.flourPerLoaf(), burn(level, house) / r.burnPerLoaf());
                if (loaves > 0) {
                    target = Bakehouses.station(level, data, house, false, villager);
                    if (target == null) return wait("waiting_oven");
                    needed = loaves * r.bakeTicks();
                    return go(Phase.BAKE);
                }
                baked = true;
            }
            if (carrying) return planned(level, data, s, house) && go(Phase.HAUL);
            fetches.addAll(Bakehouses.fetch(level, data, s, house));
            if (fetches.isEmpty()) return false;
            target = fetches.peek().at();
            return go(Phase.FETCH);
        }
        return carrying && planned(level, data, s, job) && go(Phase.HAUL);
    }

    /** Every station of the kind is taken (or can't be stood by): nothing to do but wait for one. */
    private boolean wait(String status) {
        waiting = status;
        return false;
    }

    private boolean go(Phase to) {
        phase = to;
        villager.recordId().ifPresent(id -> Bakehouses.setStatus(id,
                to == Phase.FETCH ? "fetching" : to == Phase.MILL ? "milling" : to == Phase.BAKE ? "baking" : "hauling"));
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
        done = 0;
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
        if (phase == Phase.MILL || phase == Phase.BAKE) Bakehouses.hold(level, target.key(), villager);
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
                if (f != null) Bakehouses.pickUp(level, s, villager, f);
                villager.swing(InteractionHand.MAIN_HAND);
            }
            case MILL, BAKE -> {
                BlockPos house = onShiftAt(level);
                if (house == null) { // the shift ended at the station: what's held is carried as it is
                    next(level);
                    return;
                }
                done += Techs.skill(v.worked(Bakehouses.BAKER)).multiplier * Productivity.multiplier(v);
                if ((int) done % 20 == 0) villager.swing(InteractionHand.MAIN_HAND);
                if (done < needed) return;
                if (phase == Phase.MILL) mill();
                else bake(level, data, house);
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

    /** The wheat in hand becomes flour. */
    private void mill() {
        int n = 0;
        for (ItemStack s : villager.uncarry(Items.WHEAT, Integer.MAX_VALUE)) n += s.getCount();
        carry(flour(), n);
    }

    /** The loaves planned are baked: fuel in hand is burnt as far as the oven's heat doesn't cover them, and three flour a loaf becomes bread. */
    private void bake(ServerLevel level, ConcordData data, BlockPos house) {
        Baking.Rules r = Baking.STANDARD;
        String dim = dev.concord.settlement.SettlementService.dimensionId(level);
        loaves = Math.min(loaves, Math.min(holding(flour()) / r.flourPerLoaf(), burn(level, house) / r.burnPerLoaf()));
        List<Baking.Fuel> held = new ArrayList<>();
        Map<String, Integer> counts = new HashMap<>();
        for (ItemStack s : villager.carried()) if (Bakehouses.burn(s.getItem()) > 0) counts.merge(Planting.id(s.getItem()), s.getCount(), Integer::sum);
        counts.forEach((id, n) -> held.add(new Baking.Fuel(id, Bakehouses.burn(Planting.item(id)), n)));
        for (Baking.Burnt use : Baking.fuel(loaves * r.burnPerLoaf() - data.heat(dim, house), held)) {
            Item item = Planting.item(use.item());
            int burnt = 0;
            for (ItemStack s : villager.uncarry(item, (int) use.count())) burnt += s.getCount();
            Bakehouses.heat(level, data, house, (long) burnt * Bakehouses.burn(item));
        }
        villager.uncarry(flour(), (int) (loaves * r.flourPerLoaf()));
        Bakehouses.heat(level, data, house, -loaves * r.burnPerLoaf());
        carry(Planting.item(Bakehouses.BREAD), (int) loaves);
        baked = true;
    }

    private void carry(Item item, int n) {
        List<ItemStack> out = new ArrayList<>();
        int max = new ItemStack(item).getMaxStackSize();
        for (; n > 0; n -= max) out.add(new ItemStack(item, Math.min(n, max)));
        villager.carry(out);
    }

    /** A walk that can't be made: the place is left alone for a while, and a stop there is dropped. */
    private void giveUp(ServerLevel level) {
        skip.put(target.key(), villager.tickCount + SKIP_TICKS);
        if (phase == Phase.HAUL) stops.poll();
        if (phase == Phase.FETCH) fetches.poll();
        if (phase == Phase.MILL || phase == Phase.BAKE) restUntil = villager.tickCount + REST_TICKS;
        next(level);
    }

    /** Picks the next thing to walk to, or ends the goal (target null) if there's nothing. */
    private void next(ServerLevel level) {
        walking = 0;
        done = 0;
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
