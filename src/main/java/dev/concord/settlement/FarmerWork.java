package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Professions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * A farmer's part of the work (WorkPlan has the rest). On shift they go to ripe crops and empty
 * plots, their own patch first, then anywhere on the farm, and harvest or sow them, carrying the
 * harvest (Jobs#harvest). With nothing to harvest or sow, they stand at a plot of their patch for a
 * while (tending it). Hauling comes last: with their hands full (once every plot they can sow is
 * sown) or their shift over. Where farms don't supply themselves the seed is in the stockpiles, so
 * they also haul as soon as there's nothing left to harvest.
 *
 * <p>Where to stand at a plot is one of Farms#destination's spots. Without a body, a walk from plot
 * to plot is costed as the crow flies (the fields are open ground, and a path planned for every plot
 * would cost more than it tells), and their patch is tended while they're on shift, as a body's
 * presence would.
 */
public final class FarmerWork extends WorkPlan {
    /** How long a plot is tended (ticks). */
    public static final int TEND_TICKS = 60;
    /** How near a body comes to a plot to work it. */
    private static final double REACH = 1.9;

    /** A harvest didn't fit in their hands: nothing more is picked until some of the load is gone. */
    private boolean laden;
    /** Ticks stood at the plot being tended. */
    private double tending;

    @Override
    public Professions.Profession profession() {
        return Professions.FARMER;
    }

    @Override
    protected void unloaded() {
        laden = false;
    }

    private boolean full(Carrier hands) {
        return laden || hands.carriedCount() >= ConcordConfig.FARM_CARRY.get();
    }

    /** A haul under way first, then field work (with full hands, only sowing), then hauling if it's time to, then tending. */
    @Override
    protected boolean pickAt(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, BlockPos farm) {
        tending = 0;
        if (haulOn(level, data, s, v, hands, at)) return true;
        if (nextCrop(level, data, s, v, farm, hands, at, !full(hands))) return go(Step.HARVEST);
        boolean carrying = hands.carriedCount() > 0;
        if (carrying && (full(hands) || !Logistics.selfSupplies(data, s)) && haul(level, data, s, v, hands, at)) return true;
        if (nextTend(level, data, v)) return go(Step.TEND);
        return carrying && haul(level, data, s, v, hands, at);
    }

    @Override
    protected double work(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, double ticks) {
        BlockPos farm = onShiftAt(level, v);
        if (step == Step.TEND) {
            double used = farm == null ? 0 : Math.min(ticks, TEND_TICKS - tending);
            if (used <= 0) return BREATHER; // one plot at a time, then a breather
            tending += used;
            return used;
        }
        if (farm == null) return NEXT;
        BlockPos plot = target.key();
        if (Planting.empty(level, plot)) {
            // An empty plot: sow it, with their own seed first where farms supply themselves.
            if (Planting.plant(level, data, s, farm, plot, Logistics.own(level, data, s, farm, hands.asHand()))) hands.gesture();
            else skip(level, plot, SKIP_TICKS);
            return NEXT;
        }
        Jobs.Result r = Jobs.harvest(level, data, s, farm, plot, hands);
        if (r.outcome() == Jobs.Outcome.FULL) laden = true;
        else if (r.done()) hands.gesture();
        else if (r.outcome() == Jobs.Outcome.NO_ROOM) skip(level, plot, SKIP_TICKS);
        return NEXT;
    }

    /** harvesting, sowing or tending. */
    @Override
    protected String doing(ServerLevel level) {
        if (step == Step.TEND) return "tending";
        return target != null && Planting.empty(level, target.key()) ? "sowing" : "harvesting";
    }

    @Override
    public double reach() {
        return hauling() ? super.reach() : REACH;
    }

    @Override
    public double hop(BlockPos at, Access.Destination to) {
        return hauling() ? Double.NaN : Math.max(1, at.distManhattan(to.key()));
    }

    /** A pass is five of a body's 20-tick turns at the farm (ConcordVillager). */
    @Override
    public void pass(ServerLevel level, VillagerRecord v) {
        if (onShiftAt(level, v) == null || Stranded.is(v.id())) return;
        for (int i = 0; i < 5; i++) Labour.tend(level, v);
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
}
