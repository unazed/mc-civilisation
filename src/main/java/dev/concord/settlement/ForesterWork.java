package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Forestry;
import dev.concord.sim.Professions;
import dev.concord.sim.Techs;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * A forester's part of the work (WorkPlan has the rest), as a farmer's: on shift they go to grown
 * trees and ready stools (felling or cutting them takes time, by the logs and their skill) and to
 * empty stands there's a sapling for, their own share of the stands first, then anywhere at the
 * lodge. With nothing to fell, cut or plant they tend a stand of their share for a while. Hauling
 * comes last: with their hands full or their shift over, or as soon as there's nothing to do where
 * the saplings are in the stockpiles. Without a body a walk between stands is costed as the crow
 * flies, and their share is tended while they're on shift.
 */
public final class ForesterWork extends WorkPlan {
    /** How near a body comes to a stand to work it: from any of its spots (Forests.WORK_FROM out, a step down). */
    private static final double REACH = 4.0;

    /** A felling didn't fit in their hands: nothing more is felled until some of the load is gone. */
    private boolean laden;
    /** Ticks spent at the stand being worked or tended, and what the work there takes. */
    private double spent, needs;

    @Override
    public Professions.Profession profession() {
        return Professions.FORESTER;
    }

    @Override
    protected void unloaded() {
        laden = false;
    }

    private boolean full(Carrier hands) {
        return laden || hands.room() <= 0;
    }

    @Override
    protected boolean pickAt(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, BlockPos lodge) {
        spent = 0;
        needs = 0;
        if (haulOn(level, data, s, v, hands, at)) return true;
        if (nextStand(level, data, s, v, lodge, hands, at, !full(hands))) return go(Step.HARVEST);
        boolean carrying = hands.carriedCount() > 0;
        if (carrying && (full(hands) || !Logistics.selfSupplies(data, s)) && haul(level, data, s, v, hands, at)) return true;
        if (nextTend(level, data, v)) return go(Step.TEND);
        return carrying && haul(level, data, s, v, hands, at);
    }

    @Override
    protected double work(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, double ticks) {
        BlockPos lodge = onShiftAt(level, v);
        if (step == Step.TEND) {
            double used = lodge == null ? 0 : Math.min(ticks, FarmerWork.TEND_TICKS - spent);
            if (used <= 0) return BREATHER;
            spent += used;
            return used;
        }
        if (lodge == null) return NEXT;
        BlockPos stand = target.key();
        Forests.Holds h = Forests.holds(level, stand);
        if (h == Forests.Holds.EMPTY) {
            if (Forests.plant(level, data, s, lodge, stand, Logistics.own(level, data, s, lodge, hands.asHand()))) hands.gesture();
            else skip(level, stand, SKIP_TICKS);
            return NEXT;
        }
        if (h != Forests.Holds.TREE && h != Forests.Holds.CUT) return NEXT;
        if (h == Forests.Holds.TREE && needs <= 0 && Forests.tooBig(level, lodge, stand)) {
            skip(level, stand, SKIP_TICKS); // too much timber for one load: it's left standing
            return NEXT;
        }
        if (needs <= 0) {
            // Felling takes its time: by the logs, less for a practised hand.
            double skill = Techs.skill(v.worked(Professions.FORESTER.work().id())).multiplier;
            needs = (h == Forests.Holds.TREE ? Forests.fellTicks(level, lodge, stand) : Forestry.cutTicks()) / Math.max(0.25, skill);
        }
        if (spent < needs) {
            double used = Math.min(ticks, needs - spent);
            spent += used;
            if (spent < needs) return used;
        }
        Jobs.Result r = h == Forests.Holds.TREE ? Forests.fell(level, data, s, lodge, stand, hands, needs)
                : Forests.cut(level, data, s, lodge, stand, hands, needs);
        if (r.outcome() == Jobs.Outcome.FULL) laden = true;
        else if (r.done()) hands.gesture();
        return NEXT;
    }

    /** felling, cutting, planting or tending. */
    @Override
    protected String doing(ServerLevel level) {
        if (step == Step.TEND) return "tending";
        if (target == null) return "planting";
        return switch (Forests.holds(level, target.key())) {
            case TREE -> "felling";
            case CUT -> "cutting";
            default -> "planting";
        };
    }

    @Override
    public double reach() {
        return hauling() ? super.reach() : REACH;
    }

    @Override
    public double hop(BlockPos at, Access.Destination to) {
        return hauling() ? Double.NaN : Math.max(1, at.distManhattan(to.key()));
    }

    /** A pass is five of a body's 20-tick turns at the lodge (ConcordVillager). */
    @Override
    public void pass(ServerLevel level, VillagerRecord v) {
        if (onShiftAt(level, v) == null || Stranded.is(v.id())) return;
        for (int i = 0; i < 5; i++) Forests.tend(level, v);
    }

    /** A random stand of their share that's growing, to go and tend. */
    private boolean nextTend(ServerLevel level, ConcordData data, VillagerRecord v) {
        List<Long> share = new ArrayList<>(Forests.patchOf(level, data, v));
        share.removeIf(p -> {
            BlockPos stand = Farms.unpack(p);
            Forests.Holds h = Forests.holds(level, stand);
            return skipped(level, stand) || h != Forests.Holds.SAPLING && h != Forests.Holds.STOOL;
        });
        if (share.isEmpty()) return false;
        target = Forests.destination(level, Farms.unpack(share.get(level.random.nextInt(share.size()))));
        return target != null;
    }

    /**
     * The nearest grown tree or ready stool (if they can carry more), or empty stand there's a
     * sapling for, at their lodge, reachable and not being left alone; their own share first.
     */
    private boolean nextStand(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, BlockPos lodge, Carrier hands,
                              BlockPos at, boolean fell) {
        boolean plant = Forests.canPlant(level, data, s, lodge, Logistics.own(level, data, s, lodge, hands.asHand()));
        if (!fell && !plant) return false;
        Set<Long> mine = Forests.patchOf(level, data, v);
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        boolean bestMine = false;
        for (long p : Forests.reachable(level, data, lodge)) {
            boolean own = mine.contains(p);
            if (bestMine && !own) continue;
            BlockPos stand = Farms.unpack(p);
            if (skipped(level, stand)) continue;
            Forests.Holds h = Forests.holds(level, stand);
            boolean ready = h == Forests.Holds.TREE || h == Forests.Holds.CUT;
            if (!(fell && ready) && !(plant && h == Forests.Holds.EMPTY)) continue;
            double d = at.distToCenterSqr(stand.getX() + 0.5, stand.getY() + 1, stand.getZ() + 0.5);
            if (d < bestD || own && !bestMine) {
                bestD = d;
                best = stand;
                bestMine = own;
            }
        }
        if (best == null) return false;
        target = Forests.destination(level, best);
        return target != null;
    }
}
