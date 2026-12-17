package dev.concord.settlement;

import dev.concord.sim.Husbandry;
import dev.concord.sim.Professions;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * A herder's part of the work (WorkPlan has the rest), at a pen (Pens). From beside the pen's block:
 * once its trough is under a day of what its animals eat they fill it from the stockpiles the pen
 * draws from, an armful at a time, up to two days. Inside it, through its gate: they milk the cows
 * that are due (a bucket from the stockpiles each), shear the sheep, and gather the eggs lying
 * about, slaughter what's over the number the pen keeps of a kind and pair off two of a kind
 * that's under it, then carry it all in. The rest of their shift they tend the herd.
 */
public final class HerderWork extends WorkPlan {
    /** A while with the herd, before a breather. */
    private static final double TEND_TICKS = 600;
    /** Eggs are gathered once so many lie about (or any, with something already in hand): not a walk an egg. */
    private static final int EGGS = 4;
    /** Until when milking is left: there was no bucket to be had. */
    private long noBucket;

    private final List<Duty> duties = List.of(
            duty("filling", t -> !Pens.low(t.level(), t.data(), t.here()) ? null
                            : Pens.stocked(t.level(), t.data(), t.s(), t.here()) ? by(t) : blocked("no_fodder"),
                    pieces(t -> Pens.FILL_TICKS / skill(t), t -> {
                        if (!Pens.fill(t.level(), t.data(), t.s(), t.here())) return false;
                        t.hands().gesture();
                        return Pens.room(t.level(), t.data(), t.here());
                    })),
            duty("milking", t -> full(t) || t.level().getGameTime() < noBucket
                            || Economy.stock(t.level(), t.data(), t.s()).getOrDefault(Pens.BUCKET, 0L) <= 0 ? null
                            : to(t, Pens.ready(t.level(), t.data(), t.here(), Husbandry.COW)),
                    after(t -> Pens.MILK_TICKS / skill(t), t -> {
                        List<ItemStack> milk = Pens.milk(t.level(), t.data(), t.s(), t.here(), t.at());
                        if (milk != null && milk.isEmpty()) noBucket = t.level().getGameTime() + SKIP_TICKS;
                        take(t, milk);
                    })),
            // A shearing is up to three wool: only with room for all of it.
            duty("shearing", t -> !t.hands().fits(3) ? null : to(t, Pens.ready(t.level(), t.data(), t.here(), Husbandry.SHEEP)),
                    after(t -> Pens.SHEAR_TICKS / skill(t), t -> take(t, Pens.shear(t.level(), t.data(), t.s(), t.here(), t.at())))),
            duty("gathering", t -> {
                if (full(t)) return null;
                int lying = Pens.eggs(t.level(), t.here());
                return lying >= EGGS || lying > 0 && t.carrying() ? to(t, Pens.lying(t.level(), t.here())) : null;
            }, once(t -> take(t, Pens.gather(t.level(), t.data(), t.s(), t.here(), t.at(), t.hands().room())))),
            // Over the number kept, the longest kept go; under it, two are paired off (each fed from the trough).
            duty("culling", t -> !t.hands().fits(Pens.CARCASS) ? null : to(t, Pens.surplus(t.level(), t.data(), t.here())),
                    after(t -> Pens.CULL_TICKS / skill(t), t -> take(t, Pens.cull(t.level(), t.data(), t.s(), t.here(), t.at())))),
            duty("pairing", t -> t.carrying() ? null : to(t, Pens.suitors(t.level(), t.data(), t.here())),
                    after(t -> Pens.PAIR_TICKS, t -> {
                        if (Pens.pair(t.level(), t.data(), t.here(), t.at())) t.hands().gesture();
                    })),
            HAUL,
            duty("tending", this::by, stay(TEND_TICKS, t -> !Pens.low(t.level(), t.data(), t.here()), (t, ticks) -> { })));

    @Override
    public Professions.Profession profession() {
        return Professions.HERDER;
    }

    @Override
    protected List<Duty> duties(Turn t) {
        return duties;
    }

    private Access.Destination by(Turn t) {
        return spot(t, t.here(), () -> Pens.destination(t.level(), t.here()));
    }

    /**
     * By the nearest of these, inside the pen; null if there are none, or the inside is being left
     * alone (they couldn't walk in: the pen's told, for its screen), so what's done outside goes on.
     */
    private Access.Destination to(Turn t, List<? extends Entity> them) {
        if (them.isEmpty()) return null;
        if (skipped(t.level(), Pens.front(t.level(), t.here()))) {
            Pens.shutOut(t.level(), t.here());
            return null;
        }
        Entity best = null;
        double bestD = Double.MAX_VALUE;
        for (Entity e : them) {
            double d = e.distanceToSqr(t.at().getX() + 0.5, t.at().getY(), t.at().getZ() + 0.5);
            if (d < bestD) {
                best = e;
                bestD = d;
            }
        }
        BlockPos cell = best.blockPosition();
        return Pens.beside(t.level(), t.here(), cell);
    }

    /** What was got goes into their hands (null: the animal had wandered off, nothing was). */
    private static void take(Turn t, List<ItemStack> got) {
        if (got == null || got.isEmpty()) return;
        t.hands().collect(t.level(), t.at(), got);
        t.hands().gesture();
    }

    private static double skill(Turn t) {
        return t.skill(Professions.HERDER.work());
    }
}
