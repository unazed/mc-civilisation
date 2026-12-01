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

    // ---- the machines ----

    /** A quern: wheat waiting, flour made, and the work done on the wheat being milled (ticks). */
    public record Quern(int wheat, int flour, double progress) {
    }

    /**
     * A quern worked for so many ticks: a wheat at a time becomes a flour, while there's wheat and
     * the flour has room (holds: what its slot takes). Work on nothing is lost.
     */
    public static Quern mill(Quern q, int holds, double work, Rules r) {
        int wheat = q.wheat(), flour = q.flour();
        double progress = q.progress();
        while (work > EPS) {
            if (wheat <= 0 || flour >= holds) {
                progress = 0;
                break;
            }
            double step = Math.min(work, r.millTicks() - progress);
            progress += step;
            work -= step;
            if (progress >= r.millTicks() - EPS) {
                progress = 0;
                wheat--;
                flour++;
            }
        }
        return new Quern(wheat, flour, progress);
    }

    /** An oven: flour waiting, fuel items waiting, bread made, heat left (ticks of burn), and the work done on the loaf in it (ticks). */
    public record Oven(int flour, int fuel, int bread, double burn, double progress) {
    }

    /**
     * An oven left to bake for so many ticks: a loaf at a time, taking its flour when it's done,
     * while there's flour for one and the bread has room. Baking uses heat as it goes (a loaf's
     * burn over a loaf's time); short of heat it lights a fuel item (fuelBurn: what one burns
     * for), and with none it waits as it is. Heat is only used while something bakes.
     */
    public static Oven bake(Oven o, int fuelBurn, int holds, double work, Rules r) {
        int flour = o.flour(), fuel = o.fuel(), bread = o.bread();
        double burn = Math.max(0, o.burn()), progress = o.progress();
        double rate = r.bakeTicks() <= 0 ? 0 : r.burnPerLoaf() / r.bakeTicks();
        while (work > EPS) {
            if (flour < r.flourPerLoaf() || bread >= holds) {
                progress = 0;
                break;
            }
            double step = Math.min(work, r.bakeTicks() - progress);
            if (burn < step * rate - EPS) {
                if (fuel > 0 && fuelBurn > 0) {
                    fuel--;
                    burn += fuelBurn;
                    continue;
                }
                step = burn / rate;
                if (step <= EPS) break;
            }
            burn = Math.max(0, burn - step * rate);
            progress += step;
            work -= step;
            if (progress >= r.bakeTicks() - EPS) {
                progress = 0;
                flour -= r.flourPerLoaf();
                bread++;
            }
        }
        return new Oven(flour, fuel, bread, burn, progress);
    }

    private static final double EPS = 1e-9;

    /** An oven as the baker fuelling it sees it: flour waiting, room for more, and the burn to hand (heat left and the fuel in it). */
    public record Fire(int flour, int room, double burn) {
    }

    /**
     * The burn a bakehouse's ovens are short of: for the flour in each, and for so much more on
     * its way to the one with the most room (where it'll be put, with its fuel; all of it counts,
     * as the oven bakes room for it meanwhile). Heat isn't shared between ovens.
     */
    public static long shortfall(List<Fire> ovens, long coming, Rules r) {
        int to = -1;
        for (int i = 0; i < ovens.size(); i++) if (to < 0 || ovens.get(i).room() > ovens.get(to).room()) to = i;
        long need = 0;
        for (int i = 0; i < ovens.size(); i++) {
            Fire f = ovens.get(i);
            long loaves = (f.flour() + (i == to ? Math.max(0, coming) : 0)) / r.flourPerLoaf();
            need += Math.max(0, (long) Math.ceil(loaves * (double) r.burnPerLoaf() - f.burn() - EPS));
        }
        return need;
    }

    /** What a baker fetches: wheat for a quern, or flour for the ovens, and fuel for the ovens. */
    public record Fetch(long wheat, long flour, List<Burnt> fuel) {
        public Fetch(long wheat, List<Burnt> fuel) {
            this(wheat, 0, fuel);
        }

        public long items() {
            long n = wheat + flour;
            for (Burnt f : fuel) n += f.count();
            return n;
        }

        public boolean empty() {
            return items() == 0;
        }
    }

    /**
     * A baker's fetch: as much wheat as they can carry of what there is to mill (wheat: what's to
     * be had and a free quern has room for; none without one), with the fuel the ovens are short
     * of for their flour and for this wheat's share to bake, all of it fitting in the hands
     * together. With no wheat to fetch it's the fuel alone.
     */
    public static Fetch fetch(int carry, long wheat, LongUnaryOperator toBake, List<Fire> ovens, List<Fuel> fuels, Rules r) {
        return fetch(carry, wheat, 0, toBake, ovens, fuels, r);
    }

    /**
     * As above, and with no wheat to fetch, flour for the ovens instead (flour: what's to be had
     * and the ovens have room for, none where the bakehouse shouldn't buy any in), with the fuel
     * to bake it, all fitting in the hands together. Wheat always goes first.
     */
    public static Fetch fetch(int carry, long wheat, long flour, LongUnaryOperator toBake, List<Fire> ovens, List<Fuel> fuels, Rules r) {
        for (long room = Math.min(carry, Math.max(0, wheat)); room > 0; room--) {
            long coming = ovens.isEmpty() ? 0 : Math.min(Math.max(0, toBake.applyAsLong(room)), room);
            Fetch f = new Fetch(room, fuel(shortfall(ovens, coming, r), fuels));
            if (f.items() <= carry) return f;
        }
        if (!ovens.isEmpty()) {
            for (long room = Math.min(carry, Math.max(0, flour)); room > 0; room--) {
                Fetch f = new Fetch(0, room, fuel(shortfall(ovens, room, r), fuels));
                if (f.items() <= carry) return f;
            }
        }
        List<Burnt> out = new ArrayList<>();
        long left = carry;
        for (Burnt b : fuel(shortfall(ovens, 0, r), fuels)) {
            if (left <= 0) break;
            long n = Math.min(left, b.count());
            out.add(new Burnt(b.item(), n));
            left -= n;
        }
        return new Fetch(0, out);
    }
}
