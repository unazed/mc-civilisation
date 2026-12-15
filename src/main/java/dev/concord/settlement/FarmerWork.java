package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Professions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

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

    /** Field work (with full hands, only sowing), then hauling if it's time to, then tending, then hauling whatever's in hand. */
    private final List<Duty> duties = List.of(
            duty(t -> Planting.empty(t.level(), target.key()) ? "sowing" : "harvesting", this::crop, this::sowOrPick),
            haul(t -> full(t) || !Logistics.selfSupplies(t.data(), t.s())),
            duty("tending", this::patch, stay(TEND_TICKS, t -> true, (t, ticks) -> { })), // one plot at a time, then a breather
            HAUL);

    @Override
    public Professions.Profession profession() {
        return Professions.FARMER;
    }

    @Override
    protected List<Duty> duties(Turn t) {
        return duties;
    }

    /**
     * The nearest ripe crop (if their hands take more) or empty plot there's seed for on their farm
     * that's reachable and not being left alone, their own patch first.
     */
    private Access.Destination crop(Turn t) {
        ServerLevel level = t.level();
        BlockPos farm = t.here();
        boolean ripe = !full(t);
        Planting.Hand own = Logistics.own(level, t.data(), t.s(), farm, t.hands().asHand());
        boolean sow = Planting.canPlant(level, t.data(), t.s(), farm, own, false);
        boolean flood = Paddies.any() && Planting.canPlant(level, t.data(), t.s(), farm, own, true); // flooded plots take the mix's water seeds
        if (!ripe && !sow && !flood) return null;
        Set<Long> bad = Farms.unreachable(level, t.data(), farm);
        BlockPos plot = nearest(t, Farms.plots(level, t.data(), SettlementService.dimensionId(level), farm), Labour.patchOf(level, t.data(), t.v()),
                p -> !bad.contains(dev.concord.room.RoomScanner.pack(p.getX(), p.getY(), p.getZ())) && (ripe && Farms.ripe(level, p) || (sow || flood) && Planting.empty(level, p) && (Paddies.is(level, p) ? flood : sow)));
        return plot == null ? null : Farms.destination(level, plot);
    }

    /** A random plot in their patch to go and tend. */
    private Access.Destination patch(Turn t) {
        BlockPos plot = anyOf(t, Labour.patchOf(t.level(), t.data(), t.v()), p -> true);
        return plot == null ? null : Farms.destination(t.level(), plot);
    }

    /** At a plot: an empty one is sown (with their own seed first where farms supply themselves), a ripe one harvested. */
    private double sowOrPick(Turn t, double ticks) {
        BlockPos farm = t.here(), plot = target.key();
        if (farm == null) return NEXT;
        ServerLevel level = t.level();
        if (Planting.empty(level, plot)) {
            if (Planting.plant(level, t.data(), t.s(), farm, plot, Logistics.own(level, t.data(), t.s(), farm, t.hands().asHand()))) t.hands().gesture();
            else skip(level, plot, SKIP_TICKS);
            return NEXT;
        }
        Jobs.Result r = Jobs.harvest(level, t.data(), t.s(), farm, plot, t.hands());
        if (r.outcome() == Jobs.Outcome.FULL) laden = true;
        else if (r.done()) t.hands().gesture();
        else if (r.outcome() == Jobs.Outcome.NO_ROOM) skip(level, plot, SKIP_TICKS);
        return NEXT;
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
}
