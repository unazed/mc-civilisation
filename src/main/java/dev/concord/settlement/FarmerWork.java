package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a farmer does, step by step, the same with a body or without. On shift they go to ripe
 * crops and empty plots, their own patch first, then anywhere on the farm, and harvest or sow
 * them, carrying the harvest (Jobs#harvest). With nothing to harvest or sow, they stand at a plot
 * of their patch for a while (tending it). Hauling comes last: with their hands full (once every
 * plot they can sow is sown) or their shift over, they carry the load round the stockpiles a
 * haul plan names (Logistics#round), one stop after another, and a haul once begun runs to its
 * end. Where farms don't supply themselves the seed is in the stockpiles, so they also haul as
 * soon as there's nothing left to harvest. What no stockpile has room for is thrown away.
 *
 * <p>It picks a place to go ({@link #target}); whoever runs it gets the farmer there (a body
 * walks, Unseen charges the walk's time) and then calls {@link #arrive}.
 */
public final class FarmerWork {
    /** A breather after a haul or a plot tended, or with nothing to do; how long a place that couldn't be used is left alone; how long a plot is tended (ticks). */
    public static final int REST_TICKS = 100, SKIP_TICKS = 600, TEND_TICKS = 60;

    public enum Phase { HARVEST, HAUL, TEND }

    private Phase phase;
    private Access.Destination target;
    /** The haul under way: the stops still to make, and the stockpiles it has been to. */
    private final ArrayDeque<Logistics.Stop> stops = new ArrayDeque<>();
    private final Set<BlockPos> visited = new HashSet<>();
    /** Something planned for a stop didn't fit there after all. */
    private boolean spilled;
    /** A harvest didn't fit in their hands: nothing more is picked until some of the load is gone. */
    private boolean laden;
    /** Places that couldn't be walked to or used, and until when (game time) they're left alone. */
    private final Map<BlockPos, Long> skip = new HashMap<>();
    private long planAfter, restUntil;
    /** Ticks stood at the plot being tended. */
    private double tending;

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

    /** The farm they're on shift at right now, or null. */
    public static BlockPos onShiftAt(ServerLevel level, VillagerRecord v) {
        BlockPos w = Shifts.workingAt(level, v);
        return w != null && Farms.isFarm(level, w) ? w : null;
    }

    private boolean full(Carrier hands) {
        return laden || hands.carriedCount() >= ConcordConfig.FARM_CARRY.get();
    }

    private boolean skipped(ServerLevel level, BlockPos pos) {
        Long until = skip.get(pos);
        return until != null && until > level.getGameTime();
    }

    /**
     * What to do next, and where (false: nothing): a haul under way first, then field work (with
     * full hands, only sowing), then hauling if it's time to, then tending.
     */
    public boolean choose(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        target = null;
        boolean ok = !resting(level) && pick(level, data, s, v, hands, at);
        if (!ok) target = null;
        Labour.setStatus(v.id(), ok ? status(level) : null);
        return ok;
    }

    private boolean pick(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        BlockPos farm = onShiftAt(level, v);
        boolean duty = farm != null;
        boolean carrying = hands.carriedCount() > 0;
        // A baker's load is their batch, a miner's what they dug: off the farm, it's that work's to carry.
        if (!duty && (Bakehouses.of(level, data, v) != null || Mines.of(level, data, v) != null)) return false;
        if (!carrying) {
            laden = false;
            stops.clear();
            visited.clear();
            spilled = false;
        }
        if (carrying && !stops.isEmpty() && planned(level, data, s, v, hands, at)) return go(Phase.HAUL);
        if (duty && nextCrop(level, data, s, v, farm, hands, at, !full(hands))) return go(Phase.HARVEST);
        if (carrying && (!duty || full(hands) || !Logistics.selfSupplies(data, s)) && planned(level, data, s, v, hands, at)) return go(Phase.HAUL);
        if (duty && nextTend(level, data, v)) return go(Phase.TEND);
        return carrying && duty && planned(level, data, s, v, hands, at) && go(Phase.HAUL);
    }

    private boolean go(Phase to) {
        phase = to;
        tending = 0;
        return true;
    }

    /** harvesting, sowing, hauling or tending. */
    private String status(ServerLevel level) {
        if (phase == Phase.HAUL) return "hauling";
        if (phase == Phase.TEND) return "tending";
        return target != null && Planting.empty(level, target.key()) ? "sowing" : "harvesting";
    }

    /** Stops: what they were doing is dropped. */
    public void stop(VillagerRecord v) {
        target = null;
        Labour.setStatus(v.id(), null);
    }

    public String describe(ServerLevel level) {
        return target == null || phase == null ? "farm work" : "farm work: " + status(level) + " at " + target.key().toShortString();
    }

    /**
     * At the target, with up to ticks of time there. Returns the ticks used staying on (tending a
     * plot), or 0 when the visit's done: then the next target is picked (null: none, for now).
     */
    public double arrive(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, double ticks) {
        switch (phase) {
            case TEND -> {
                double used = onShiftAt(level, v) == null ? 0 : Math.min(ticks, TEND_TICKS - tending);
                if (used > 0) {
                    tending += used;
                    return used;
                }
                rest(level); // one plot at a time, then a breather
                stop(v);
                return 0;
            }
            case HARVEST -> {
                BlockPos farm = onShiftAt(level, v);
                BlockPos plot = target.key();
                if (farm == null) break;
                if (Planting.empty(level, plot)) {
                    // An empty plot: sow it, with their own seed first where farms supply themselves.
                    if (Planting.plant(level, data, s, farm, plot, Logistics.own(level, data, s, farm, hands.asHand()))) hands.gesture();
                    else skip.put(plot, level.getGameTime() + SKIP_TICKS);
                    break;
                }
                Jobs.Result r = Jobs.harvest(level, data, s, farm, plot, hands);
                if (r.outcome() == Jobs.Outcome.FULL) laden = true;
                else if (r.done()) hands.gesture();
                else if (r.outcome() == Jobs.Outcome.NO_ROOM) skip.put(plot, level.getGameTime() + SKIP_TICKS);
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

    /** A walk that can't be made: the place is left alone for a while (a stockpile drops out of the haul). */
    public void giveUp(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        if (target != null) skip.put(target.key(), level.getGameTime() + SKIP_TICKS);
        if (phase == Phase.HAUL) stops.poll();
        next(level, data, s, v, hands, at);
    }

    /** Picks the next thing to go to, or stops (target null) for a breather if there's nothing. */
    private void next(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        if (!choose(level, data, s, v, hands, at)) {
            target = null;
            rest(level);
        }
    }

    /** A random plot in their patch to go and tend. */
    private boolean nextTend(ServerLevel level, ConcordData data, VillagerRecord v) {
        List<Long> patch = new ArrayList<>(Labour.patchOf(level, data, v));
        patch.removeIf(p -> skipped(level, Farms.unpack(p)));
        if (patch.isEmpty()) return false;
        target = Farms.destination(level, Farms.unpack(patch.get(level.random.nextInt(patch.size()))));
        return target != null;
    }

    /**
     * The nearest ripe crop (if they're picking) or empty plot there's seed for on this worker's farm
     * that's reachable and not being left alone.
     */
    private boolean nextCrop(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, BlockPos farm, Carrier hands,
                             BlockPos at, boolean ripe) {
        Set<Long> bad = Farms.unreachable(level, data, farm);
        boolean sow = Planting.canPlant(level, data, s, farm, Logistics.own(level, data, s, farm, hands.asHand()));
        if (!ripe && !sow) return false;
        Set<Long> mine = Labour.patchOf(level, data, v);
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        boolean bestMine = false;
        for (long p : Farms.plots(level, data, SettlementService.dimensionId(level), farm)) {
            if (bad.contains(p)) continue;
            boolean own = mine.contains(p);
            if (bestMine && !own) continue; // their own patch first, then help elsewhere
            BlockPos plot = Farms.unpack(p);
            if (skipped(level, plot)) continue;
            if (!(ripe && Farms.ripe(level, plot)) && !(sow && Planting.empty(level, plot))) continue;
            double d = at.distToCenterSqr(plot.getX() + 0.5, plot.getY() + 1, plot.getZ() + 0.5);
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
    private boolean planned(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        if (stops.isEmpty()) {
            long now = level.getGameTime();
            if (now < planAfter) return false;
            Set<BlockPos> blocked = new HashSet<>();
            skip.forEach((pos, until) -> {
                if (until > now) blocked.add(pos);
            });
            Logistics.Round round = Logistics.round(level, data, s, Shifts.farmOf(level, data, v), at, hands.carried(), visited, blocked);
            stops.addAll(round.stops());
            if (stops.isEmpty()) {
                if (round.full() && !round.spare().isEmpty()) {
                    Logistics.discard(hands, round.spare());
                    laden = false;
                } else {
                    planAfter = now + SKIP_TICKS;
                }
                visited.clear();
                spilled = false;
                return false;
            }
        }
        target = stops.peek().at();
        return true;
    }

    /** Beside a stockpile: puts this stop's share in, and plans on past it if something didn't fit. */
    private void deliver(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        Logistics.Stop stop = stops.poll();
        if (stop == null) return;
        int before = hands.carriedCount();
        spilled |= Logistics.unload(level, hands, stop) > 0;
        visited.add(stop.store());
        if (hands.carriedCount() < before) {
            laden = false;
            hands.gesture();
        }
        if (!stops.isEmpty()) return;
        planAfter = 0;
        if (spilled && hands.carriedCount() > 0 && planned(level, data, s, v, hands, at)) return; // on to the stockpiles not yet tried
        visited.clear();
        spilled = false;
    }
}
