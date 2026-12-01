package dev.concord.entity;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.settlement.Access;
import dev.concord.settlement.Farms;
import dev.concord.settlement.Jobs;
import dev.concord.settlement.Logistics;
import dev.concord.settlement.Planting;
import dev.concord.settlement.SettlementService;
import dev.concord.settlement.Shifts;
import dev.concord.settlement.Stranded;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;

import java.util.ArrayDeque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * By day, a farm worker walks to ripe crops and empty plots, their own patch first, then anywhere
 * on the farm, and harvests or sows them, carrying the harvest (see Jobs#harvest). With nothing to
 * harvest or sow, they walk their patch (tending it). Hauling comes last: with their hands full
 * (once every plot they can sow is sown) or their shift over, they carry the load round the
 * stockpiles a haul plan names (Logistics#round), one stop after another, and a haul once begun
 * runs to its end. Where farms don't supply themselves the seed is in the stockpiles, so they
 * also haul as soon as there's nothing left to harvest. What no stockpile has room for is thrown
 * away. Their hauling walks teach how long real walks take (Walking).
 */
public class FarmWorkGoal extends Goal implements Described {
    private static final double REACH = 1.9;
    /** Between rounds, and after finding nothing to do. */
    private static final int REST_TICKS = 100;
    /** How long a plot that couldn't be pathed to, or whose harvest didn't fit, is left alone. */
    private static final int SKIP_TICKS = 600;
    /** Give up on a walk that takes longer than this. */
    private static final int WALK_LIMIT = 400;

    /** How long they stand at a plot they're tending. */
    private static final int TEND_TICKS = 60;

    private enum Phase { HARVEST, HAUL, TEND }

    private final ConcordVillager villager;
    private Phase phase;
    private Access.Destination target;
    /** The haul under way: the stops still to make, and the stockpiles it has been to. */
    private final ArrayDeque<Logistics.Stop> stops = new ArrayDeque<>();
    private final Set<BlockPos> visited = new HashSet<>();
    /** Something planned for a stop didn't fit there after all. */
    private boolean spilled;
    /** A haul that found nowhere to go isn't planned again before this. */
    private int planAfter;
    /** A harvest didn't fit in their hands: nothing more is picked until some of the load is gone. */
    private boolean laden;
    private int walking;
    private int restUntil;
    private int tending;
    private final Map<BlockPos, Integer> skip = new HashMap<>();
    /** The haul walk under way: when it started (-1: none) and its planned length. */
    private int walkStart = -1;
    private double walkBlocks;

    public FarmWorkGoal(ConcordVillager villager) {
        this.villager = villager;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private Optional<ServerLevel> server() {
        return villager.level() instanceof ServerLevel sl ? Optional.of(sl) : Optional.empty();
    }

    private Optional<VillagerRecord> record(ServerLevel level) {
        return villager.recordId().flatMap(id -> ConcordData.get(level.getServer()).villager(id));
    }

    /** The farm they're on shift at right now, or null. */
    private static BlockPos farm(ServerLevel level, VillagerRecord v) {
        BlockPos w = Shifts.workingAt(level, v);
        return w != null && Farms.isFarm(level, w) ? w : null;
    }

    private boolean onDuty(ServerLevel level) {
        if (villager.isSleeping()) return false;
        Optional<VillagerRecord> v = record(level);
        return v.isPresent() && !Stranded.is(v.get().id()) && farm(level, v.get()) != null;
    }

    private Optional<Settlement> settlement(ServerLevel level) {
        return record(level).flatMap(v -> ConcordData.get(level.getServer()).settlement(v.settlementId()));
    }

    private boolean selfSupplies(ServerLevel level) {
        return settlement(level).map(s -> Logistics.selfSupplies(ConcordData.get(level.getServer()), s)).orElse(false);
    }

    @Override
    public boolean canUse() {
        if (villager.tickCount < restUntil) return false;
        Optional<ServerLevel> sl = server();
        if (sl.isEmpty() || villager.isSleeping()) return false;
        if (choose(sl.get())) return true;
        restUntil = villager.tickCount + REST_TICKS;
        return false;
    }

    /**
     * Picks what to do next and where to: a haul under way first, then field work (with full hands,
     * only sowing), then hauling if it's time to, then tending. False if there's nothing to do.
     */
    private boolean choose(ServerLevel level) {
        boolean duty = onDuty(level);
        boolean carrying = villager.carriedCount() > 0;
        // A baker's load is their batch: off the farm, it's the bake goal's to carry.
        if (!duty && record(level).map(v -> dev.concord.settlement.Bakehouses.of(level, ConcordData.get(level.getServer()), v) != null).orElse(false)) {
            return false;
        }
        if (!carrying) {
            laden = false;
            stops.clear();
            visited.clear();
            spilled = false;
        }
        if (carrying && !stops.isEmpty() && planned(level)) return go(Phase.HAUL);
        if (duty && nextCrop(level, !full())) return go(Phase.HARVEST);
        if (carrying && (!duty || full() || !selfSupplies(level)) && planned(level)) return go(Phase.HAUL);
        if (duty && nextTend(level)) return go(Phase.TEND);
        return carrying && duty && planned(level) && go(Phase.HAUL);
    }

    private boolean go(Phase to) {
        phase = to;
        return true;
    }
    @Override
    public String describe() {
        if (target == null || phase == null) return "farm work";
        BlockPos at = target.key();
        return "farm work: " + status() + " at " + at.toShortString();
    }

    private String status() {
        if (phase == Phase.HAUL) return "hauling";
        if (phase == Phase.TEND) return "tending";
        return target != null && villager.level() instanceof ServerLevel sl && Planting.empty(sl, target.key()) ? "sowing" : "harvesting";
    }

    @Override
    public boolean canContinueToUse() {
        return target != null && (phase == Phase.HAUL || server().map(this::onDuty).orElse(false));
    }

    private boolean full() {
        return laden || villager.carriedCount() >= dev.concord.ConcordConfig.FARM_CARRY.get();
    }

    @Override
    public void start() {
        walking = 0;
        tending = 0;
        villager.recordId().ifPresent(id -> dev.concord.settlement.Labour.setStatus(id, status()));
    }

    @Override
    public void stop() {
        target = null;
        villager.recordId().ifPresent(id -> dev.concord.settlement.Labour.setStatus(id, null));
        villager.getNavigation().stop();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        ServerLevel level = server().orElse(null);
        if (level == null || target == null) return;
        BlockPos look = target.blocks().get(target.blocks().size() - 1);
        villager.getLookControl().setLookAt(look.getX() + 0.5, look.getY() + 0.5, look.getZ() + 0.5);
        if (++walking > WALK_LIMIT) {
            giveUp(level);
            return;
        }
        if (!near(target)) {
            if (villager.getNavigation().isDone() && Access.canPlan(villager)) {
                Path p = Access.path(villager, target);
                if (p == null) {
                    giveUp(level);
                } else {
                    villager.getNavigation().moveTo(p, 0.6);
                    if (phase == Phase.HAUL && walkStart < 0) {
                        walkStart = villager.tickCount;
                        walkBlocks = dev.concord.settlement.Walking.length(p);
                    }
                }
            }
            return;
        }
        villager.getNavigation().stop();
        if (phase == Phase.TEND) {
            if (++tending < TEND_TICKS) return;
            target = null; // one plot at a time, then a breather
            restUntil = villager.tickCount + REST_TICKS;
            return;
        }
        if (phase == Phase.HARVEST) {
            Optional<VillagerRecord> rec = record(level);
            rec.flatMap(v -> ConcordData.get(level.getServer()).settlement(v.settlementId())).ifPresent(s -> {
                ConcordData data = ConcordData.get(level.getServer());
                BlockPos farm = farm(level, rec.get());
                if (farm == null) return;
                if (Planting.empty(level, target.key())) {
                    // An empty plot: sow it, with their own seed first where farms supply themselves.
                    if (Planting.plant(level, data, s, farm, target.key(), Logistics.own(level, data, s, farm, villager))) {
                        villager.swing(InteractionHand.MAIN_HAND);
                    } else {
                        skip.put(target.key(), villager.tickCount + SKIP_TICKS);
                    }
                    return;
                }
                Jobs.Result r = Jobs.harvest(level, data, s, farm, target.key(), villager);
                if (r.outcome() == Jobs.Outcome.FULL) laden = true;
                else if (r.done()) villager.swing(InteractionHand.MAIN_HAND);
                else if (r.outcome() == Jobs.Outcome.NO_ROOM) skip.put(target.key(), villager.tickCount + SKIP_TICKS);
            });
        } else {
            deliver(level);
            if (stops.isEmpty()) { // the haul's over: a breather
                restUntil = villager.tickCount + REST_TICKS;
                target = null;
                return;
            }
        }
        next(level);
    }

    /** A walk that can't be made: the place is left alone for a while (a stockpile drops out of the haul). */
    private void giveUp(ServerLevel level) {
        skip.put(target.key(), villager.tickCount + SKIP_TICKS);
        if (phase == Phase.HAUL) stops.poll();
        next(level);
    }

    /** Picks the next thing to walk to, or ends the goal (target null) if there's nothing. */
    private void next(ServerLevel level) {
        walking = 0;
        tending = 0;
        villager.getNavigation().stop();
        walkStart = -1;
        if (choose(level)) {
            villager.recordId().ifPresent(id -> dev.concord.settlement.Labour.setStatus(id, status()));
        } else {
            target = null;
            restUntil = villager.tickCount + REST_TICKS;
        }
    }

    /** A random plot in their patch to walk to and tend. */
    private boolean nextTend(ServerLevel level) {
        VillagerRecord v = record(level).orElse(null);
        if (v == null) return false;
        java.util.List<Long> patch = new java.util.ArrayList<>(dev.concord.settlement.Labour.patchOf(level, ConcordData.get(level.getServer()), v));
        patch.removeIf(p -> {
            Integer until = skip.get(Farms.unpack(p));
            return until != null && until > villager.tickCount;
        });
        if (patch.isEmpty()) return false;
        target = Farms.destination(level, Farms.unpack(patch.get(villager.getRandom().nextInt(patch.size()))));
        return target != null;
    }

    private boolean near(Access.Destination d) {
        double best = Double.MAX_VALUE;
        for (BlockPos b : d.blocks()) {
            best = Math.min(best, villager.distanceToSqr(b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5));
        }
        double reach = phase == Phase.HAUL ? 2.5 : REACH;
        return best < reach * reach;
    }

    /**
     * The nearest ripe crop (if they're picking) or empty plot there's seed for on this worker's farm
     * that's reachable and not being skipped.
     */
    private boolean nextCrop(ServerLevel level, boolean ripe) {
        VillagerRecord v = record(level).orElse(null);
        BlockPos farm = v == null ? null : farm(level, v);
        if (farm == null) return false;
        ConcordData data = ConcordData.get(level.getServer());
        Set<Long> bad = Farms.unreachable(level, data, farm);
        boolean sow = data.settlement(v.settlementId())
                .map(s -> Planting.canPlant(level, data, s, farm, Logistics.own(level, data, s, farm, villager))).orElse(false);
        if (!ripe && !sow) return false;
        Set<Long> mine = dev.concord.settlement.Labour.patchOf(level, data, v);
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        boolean bestMine = false;
        for (long p : Farms.plots(level, data, SettlementService.dimensionId(level), farm)) {
            if (bad.contains(p)) continue;
            boolean own = mine.contains(p);
            if (bestMine && !own) continue; // their own patch first, then help elsewhere
            BlockPos plot = Farms.unpack(p);
            Integer until = skip.get(plot);
            if (until != null && until > villager.tickCount) continue;
            if (!(ripe && Farms.ripe(level, plot)) && !(sow && Planting.empty(level, plot))) continue;
            double d = villager.distanceToSqr(plot.getX() + 0.5, plot.getY() + 1, plot.getZ() + 0.5);
            if (d < bestD || own && !bestMine) {
                bestD = d;
                best = plot;
                bestMine = own;
            }
        }
        if (best == null) return false;
        target = Farms.destination(level, best);
        return target != null;
    }

    /**
     * The next stop of the haul, planning one from what they carry if none is under way. False once
     * there's nowhere to go: then the haul is over, and what no stockpile had room for is thrown away.
     */
    private boolean planned(ServerLevel level) {
        if (stops.isEmpty()) {
            if (villager.tickCount < planAfter) return false;
            VillagerRecord v = record(level).orElse(null);
            Settlement s = settlement(level).orElse(null);
            if (v == null || s == null) return false;
            ConcordData data = ConcordData.get(level.getServer());
            Set<BlockPos> blocked = new HashSet<>();
            skip.forEach((pos, until) -> {
                if (until > villager.tickCount) blocked.add(pos);
            });
            Logistics.Round round = Logistics.round(level, data, s, Shifts.farmOf(level, data, v), villager.blockPosition(),
                    villager.carried(), visited, blocked);
            stops.addAll(round.stops());
            if (stops.isEmpty()) {
                if (round.full() && !round.spare().isEmpty()) {
                    Logistics.discard(villager, round.spare());
                    laden = false;
                } else {
                    planAfter = villager.tickCount + SKIP_TICKS;
                }
                visited.clear();
                spilled = false;
                return false;
            }
        }
        target = stops.peek().at();
        return true;
    }

    /** Beside a stockpile: puts this stop's share in, learns from the walk, and plans on if the haul's stops are done. */
    private void deliver(ServerLevel level) {
        Logistics.Stop stop = stops.poll();
        VillagerRecord v = record(level).orElse(null);
        if (v == null || stop == null) return;
        if (walkStart >= 0) dev.concord.settlement.Walking.walked(level, v, walkBlocks, villager.tickCount - walkStart);
        walkStart = -1;
        int before = villager.carriedCount();
        spilled |= Logistics.unload(level, villager, stop) > 0;
        visited.add(stop.store());
        if (villager.carriedCount() < before) {
            laden = false;
            villager.swing(InteractionHand.MAIN_HAND);
        }
        if (!stops.isEmpty()) return;
        planAfter = 0;
        if (spilled && villager.carriedCount() > 0 && planned(level)) return; // what didn't fit goes on to the stockpiles not yet tried
        visited.clear();
        spilled = false;
    }
}
