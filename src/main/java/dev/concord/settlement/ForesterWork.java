package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Forestry;
import dev.concord.sim.Professions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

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

    private final List<Duty> duties = List.of(
            duty(this::said, this::stand, this::fellOrPlant),
            haul(t -> full(t) || !Logistics.selfSupplies(t.data(), t.s())),
            duty("tending", this::growing, stay(FarmerWork.TEND_TICKS, t -> true, (t, ticks) -> { })),
            HAUL);

    @Override
    public Professions.Profession profession() {
        return Professions.FORESTER;
    }

    @Override
    protected List<Duty> duties(Turn t) {
        return duties;
    }

    /** felling, cutting or planting. */
    private String said(Turn t) {
        return switch (Forests.holds(t.level(), target.key())) {
            case TREE -> "felling";
            case CUT -> "cutting";
            default -> "planting";
        };
    }

    /**
     * The nearest grown tree or ready stool (if they can carry more), or empty stand there's a
     * sapling for, at their lodge, reachable and not being left alone; their own share first.
     */
    private Access.Destination stand(Turn t) {
        ServerLevel level = t.level();
        BlockPos lodge = t.here();
        boolean fell = !full(t);
        boolean plant = Forests.canPlant(level, t.data(), t.s(), lodge, Logistics.own(level, t.data(), t.s(), lodge, t.hands().asHand()));
        if (!fell && !plant) return null;
        BlockPos stand = nearest(t, Forests.reachable(level, t.data(), lodge), Forests.patchOf(level, t.data(), t.v()), p -> {
            Forests.Holds h = Forests.holds(level, p);
            return fell && (h == Forests.Holds.TREE || h == Forests.Holds.CUT) || plant && h == Forests.Holds.EMPTY;
        });
        return stand == null ? null : Forests.destination(level, stand);
    }

    /** A random stand of their share that's growing, to go and tend. */
    private Access.Destination growing(Turn t) {
        BlockPos stand = anyOf(t, Forests.patchOf(t.level(), t.data(), t.v()), p -> {
            Forests.Holds h = Forests.holds(t.level(), p);
            return h == Forests.Holds.SAPLING || h == Forests.Holds.STOOL;
        });
        return stand == null ? null : Forests.destination(t.level(), stand);
    }

    /** At a stand: an empty one is planted; a tree is felled or a stool cut, which takes its time (by the logs, less for a practised hand). */
    private double fellOrPlant(Turn t, double ticks) {
        BlockPos lodge = t.here(), stand = target.key();
        if (lodge == null) return NEXT;
        ServerLevel level = t.level();
        Forests.Holds h = Forests.holds(level, stand);
        if (h == Forests.Holds.EMPTY) {
            if (Forests.plant(level, t.data(), t.s(), lodge, stand, Logistics.own(level, t.data(), t.s(), lodge, t.hands().asHand()))) t.hands().gesture();
            else skip(level, stand, SKIP_TICKS);
            return NEXT;
        }
        if (h != Forests.Holds.TREE && h != Forests.Holds.CUT) return NEXT;
        if (h == Forests.Holds.TREE && needs <= 0 && Forests.tooBig(level, lodge, stand)) {
            skip(level, stand, SKIP_TICKS); // too much timber for one load: it's left standing
            return NEXT;
        }
        if (needs <= 0) {
            needs = (h == Forests.Holds.TREE ? Forests.fellTicks(level, lodge, stand) : Forestry.cutTicks()) / t.skill(Professions.FORESTER.work());
        }
        if (spent < needs) {
            double used = Math.min(ticks, needs - spent);
            spent += used;
            if (spent < needs) return used;
        }
        Jobs.Result r = h == Forests.Holds.TREE ? Forests.fell(level, t.data(), t.s(), lodge, stand, t.hands(), needs)
                : Forests.cut(level, t.data(), t.s(), lodge, stand, t.hands(), needs);
        if (r.outcome() == Jobs.Outcome.FULL) laden = true;
        else if (r.done()) t.hands().gesture();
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

    /** A pass is five of a body's 20-tick turns at the lodge (ConcordVillager). */
    @Override
    public void pass(ServerLevel level, VillagerRecord v) {
        if (onShiftAt(level, v) == null || Stranded.is(v.id())) return;
        for (int i = 0; i < 5; i++) Forests.tend(level, v);
    }
}
