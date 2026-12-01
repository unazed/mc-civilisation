package dev.concord.sim;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongUnaryOperator;

/**
 * A bakehouse's work, a batch at a time. A batch is what one baker carries through: wheat milled
 * into flour at a quern, then some share of the flour baked into bread at an oven, which burns
 * fuel. Fuel is counted in ticks of burn, as a furnace counts it; what a fuel item burns past what
 * was needed stays with the bakehouse as heat. Plain Java, unit tested.
 */
public final class Baking {
    /**
     * millTicks: work to mill one wheat. bakeTicks: work to bake one loaf. flourPerLoaf: flour a
     * loaf takes. burnPerLoaf: ticks of burn a loaf takes (a furnace's 200 an item).
     */
    public record Rules(double millTicks, double bakeTicks, int flourPerLoaf, int burnPerLoaf) {
    }

    /** One wheat a flour in 0.02 h, three flour a loaf in 0.05 h (the chains page's numbers), a furnace's burn a loaf. */
    public static final Rules STANDARD = new Rules(20, 50, 3, 200);

    /** What a batch can draw on: wheat and flour to be had, and burn (heat left over plus what the fuel to be had would give). */
    public record Supply(long wheat, long flour, long burn) {
    }

    /**
     * A batch: wheat taken and milled, flour taken as it is (a bakehouse with no quern, or out of
     * wheat), loaves baked, flour left over to send on, and the work it all takes.
     */
    public record Batch(long wheat, long flourIn, long loaves, long flourOut, double ticks) {
        public static final Batch NONE = new Batch(0, 0, 0, 0, 0);

        public boolean empty() {
            return wheat == 0 && flourIn == 0;
        }

        public long burn(Rules r) {
            return loaves * r.burnPerLoaf();
        }
    }

    private Baking() {
    }

    /**
     * The batch a baker works: as much as they can carry of what there is to take. toBake answers
     * how much of so much flour the bakehouse keeps to bake (its rules for flour; never more than
     * it's given, and no more than there's burn for); the rest leaves as flour. Without ovens
     * nothing is baked; without querns (or without wheat) flour is taken as it is, and only as
     * much as will be baked. A batch is never cut short for want of time: the work is done when
     * there's been time for all of it (see {@link Batch#ticks}).
     */
    public static Batch batch(int carry, Supply have, boolean querns, boolean ovens, LongUnaryOperator toBake, Rules r) {
        long canBurn = r.burnPerLoaf() <= 0 ? Long.MAX_VALUE : Math.max(0, have.burn()) / r.burnPerLoaf();
        if (querns && have.wheat() > 0) {
            long wheat = Math.min(carry, have.wheat());
            long loaves = ovens ? Math.min(Math.min(Math.max(0, toBake.applyAsLong(wheat)), wheat) / r.flourPerLoaf(), canBurn) : 0;
            return new Batch(wheat, 0, loaves, wheat - loaves * r.flourPerLoaf(), wheat * r.millTicks() + loaves * r.bakeTicks());
        }
        if (!ovens) return Batch.NONE;
        long loaves = Math.min(Math.min(carry, Math.max(0, have.flour())) / r.flourPerLoaf(), canBurn);
        return loaves <= 0 ? Batch.NONE : new Batch(0, loaves * r.flourPerLoaf(), loaves, 0, loaves * r.bakeTicks());
    }

    /** A batch and the fuel to take for it: together never more than a baker carries. */
    public record Load(Batch batch, List<Burnt> fuel) {
        public long items() {
            long n = batch.wheat() + batch.flourIn();
            for (Burnt f : fuel) n += f.count();
            return n;
        }
    }

    /**
     * The biggest batch whose wheat (or flour) and fuel fit in the hands together. heat is the burn
     * the bakehouse has left; the fuel taken is what the batch's loaves need past it.
     */
    public static Load load(int carry, long wheat, long flour, long heat, List<Fuel> fuels, boolean querns, boolean ovens,
                            LongUnaryOperator toBake, Rules r) {
        long burn = Math.max(0, heat);
        for (Fuel f : fuels) if (f.burn() > 0 && f.count() > 0) burn += f.burn() * f.count();
        Supply have = new Supply(wheat, flour, burn);
        for (int room = carry; room > 0; room--) {
            Batch b = batch(room, have, querns, ovens, toBake, r);
            if (b.empty()) break;
            Load l = new Load(b, fuel(b.burn(r) - heat, fuels));
            if (l.items() <= carry) return l;
        }
        return new Load(Batch.NONE, List.of());
    }

    /** A kind of fuel to be had: its id, what one burns for, and how many there are. */
    public record Fuel(String item, int burn, long count) {
    }

    /** Fuel to take: so many of an item. */
    public record Burnt(String item, long count) {
    }

    /**
     * The fuel to burn for so many ticks of burn: the longest-burning first, as few items as cover
     * it. What they burn past the need is heat left over; if they can't cover it, all of them go.
     */
    public static List<Burnt> fuel(long need, List<Fuel> have) {
        List<Fuel> order = new ArrayList<>(have);
        order.removeIf(f -> f.burn() <= 0 || f.count() <= 0);
        order.sort((a, b) -> a.burn() != b.burn() ? Integer.compare(b.burn(), a.burn()) : a.item().compareTo(b.item()));
        List<Burnt> out = new ArrayList<>();
        for (Fuel f : order) {
            if (need <= 0) break;
            long n = Math.min(f.count(), (need + f.burn() - 1) / f.burn());
            out.add(new Burnt(f.item(), n));
            need -= n * f.burn();
        }
        return out;
    }
}
