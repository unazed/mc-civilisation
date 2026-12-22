package dev.concord.sim.econ;

import dev.concord.sim.Hunger;
import dev.concord.sim.Loyalty;
import dev.concord.sim.Market;
import dev.concord.sim.Professions;
import dev.concord.sim.Techs;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleSupplier;
import java.util.function.ToDoubleFunction;

/**
 * Payday. A standard meal is worth what today's meal draws were (or the food in store, if too
 * little was drawn); each villager is owed their meals a day at that value (subsistence), and the
 * going wage is that or a share of the value they make, whichever is more. They get meals' share
 * (subsistence by how well they were fed, up to 1.2×) plus their profession's wage basket, taken
 * from the stockpiles at its value (less for what the profession doesn't want). Pay against the
 * going wage goes into their pay history. The longest-serving are paid first, but what's shared out
 * (coin) goes round by what each is owed when there isn't enough.
 */
public final class PayModule {
    /** Being fed counts for at most this much of subsistence. */
    public static final double FED_CAP = 1.2;
    /** Standard meals drawn today below which a meal is valued from the store instead. */
    public static final double DRAWN_MIN = 0.05;

    private PayModule() {
    }

    public record Rules(Hunger.Params hunger, double wageShare, double unwantedFactor, double payCap, int payHistory) {
    }

    /** A wage basket line: an item and how many a worker gets a day. */
    public record Line(String item, int count) {
    }

    /** What one villager is owed and gets, before the basket: subsistence, the going wage, and meals' share. */
    public record Owed(double perDay, double subsistence, double going, double meals) {
    }

    /** A standard meal's value: today's meal draws, else the store. */
    public static double mealValue(double drawnValue, double drawnMeals, DoubleSupplier store) {
        return drawnMeals > DRAWN_MIN ? drawnValue / drawnMeals : store.getAsDouble();
    }

    /** A standard meal's value by the food in store (stock order): value over standard meals, else the base. */
    public static double storeMealValue(Map<String, Long> stock, ToDoubleFunction<String> points, ToDoubleFunction<String> value,
                                        double mealPoints, double base) {
        double total = 0, meals = 0;
        for (Map.Entry<String, Long> e : stock.entrySet()) {
            double pts = points.applyAsDouble(e.getKey());
            if (pts <= 0 || e.getValue() <= 0) continue;
            total += e.getValue() * value.applyAsDouble(e.getKey());
            meals += e.getValue() * pts / mealPoints;
        }
        return meals > 0 ? total / meals : base;
    }

    /** Meals a day a timetable costs (hours farming and studying), with skill relief. */
    public static double perDay(double[] workHours, long farmWorked, long studyWorked, Hunger.Params p) {
        return Hunger.perDay(workHours[0], workHours[1], Techs.skill(farmWorked).multiplier, Techs.skill(studyWorked).multiplier, p);
    }

    public static Owed owed(double perDay, double mealValue, double valueMade, double[] meals, Rules r) {
        return owed(perDay, mealValue, valueMade, meals, 1, r);
    }

    /** given: the part of what they've eaten that they were given (what they bought themselves is no pay). */
    public static Owed owed(double perDay, double mealValue, double valueMade, double[] meals, double given, Rules r) {
        double subsistence = perDay * mealValue;
        double going = Market.goingWage(subsistence, Math.max(0, valueMade), r.wageShare());
        double paid = Math.min(FED_CAP, Loyalty.foodFactor(meals)) * subsistence * given;
        return new Owed(perDay, subsistence, going, paid);
    }

    /**
     * Coins that top the meals they were given up to the going wage, at so many hours a coin; and whatever they were
     * given, never left with less than a day's wage in their purse (someone fed for nothing could otherwise never
     * start buying their own). Never more than a day's work comes to (in a famine a meal, and so the going wage, can
     * be worth far more than that).
     */
    public static int coins(Owed o, double each, long purse, double dayHours, int most) {
        if (each <= 0) return 0;
        double hours = Math.min(dayHours, Math.max(0, Math.max(o.going() - o.meals(), o.going() - purse * each)));
        return (int) Math.min(most, Math.ceil(hours / each - 1e-9));
    }

    /** What there is, by what each is owed: all of it if there's enough, else in proportion, the odd ones to the first. */
    static int[] share(int[] owed, long available) {
        long total = 0;
        for (int n : owed) total += n;
        if (total <= available) return owed.clone();
        int[] out = new int[owed.length];
        long left = available;
        for (int i = 0; i < owed.length; i++) left -= out[i] = (int) (owed[i] * available / total);
        for (int i = 0; i < owed.length && left > 0; i++) {
            if (out[i] >= owed[i]) continue;
            out[i]++;
            left--;
        }
        return out;
    }

    /** One line of what someone's to get: how many they're owed, and how many of those they may take. */
    private static final class Due {
        final Line line;
        int may;

        Due(Line line) {
            this.line = line;
            this.may = line.count();
        }
    }

    /** Everyone's lines, with what's shared out cut to what there is of it. */
    private static <V> List<List<Due>> dues(Payroll<V> p, List<V> villagers, List<Owed> owed) {
        List<List<Due>> out = new ArrayList<>();
        Map<String, List<Due>> shared = new java.util.LinkedHashMap<>();
        for (int i = 0; i < villagers.size(); i++) {
            List<Due> mine = new ArrayList<>();
            String prof = p.profession(villagers.get(i));
            if (prof != null) for (Line l : p.wages(villagers.get(i), prof, owed.get(i))) {
                Due d = new Due(l);
                mine.add(d);
                if (p.shared(l.item())) shared.computeIfAbsent(l.item(), k -> new ArrayList<>()).add(d);
            }
            out.add(mine);
        }
        shared.forEach((item, all) -> {
            int[] may = share(all.stream().mapToInt(d -> d.line.count()).toArray(), p.available(item));
            for (int i = 0; i < may.length; i++) all.get(i).may = may[i];
        });
        return out;
    }

    /** The value they make a day: for a job that makes nothing itself (Professions.serves), what the others with work make on average. */
    public static <V> double made(V v, Iterable<V> all, java.util.function.Function<V, String> profession, ToDoubleFunction<V> valueMade) {
        if (!Professions.serves(profession.apply(v))) return valueMade.applyAsDouble(v);
        double total = 0;
        int n = 0;
        for (V w : all) {
            String prof = profession.apply(w);
            if (prof == null || Professions.serves(prof) || valueMade.applyAsDouble(w) < 0) continue;
            total += valueMade.applyAsDouble(w);
            n++;
        }
        return n > 0 ? total / n : valueMade.applyAsDouble(v);
    }

    private static <V> double made(Payroll<V> p, List<V> all, V v) {
        return made(v, all, p::profession, x -> p.pay(x).valueMade());
    }

    /** Pays everyone; emits the payday when the probe is on and returns it either way. */
    public static <V> Trace.Payday payday(Payroll<V> p, Rules r, long time, String settlement, Probe probe) {
        double drawnValue = p.drawnValue(), drawnMeals = p.drawnMeals();
        double mv = mealValue(drawnValue, drawnMeals, p::storeMealValue);
        List<V> villagers = new ArrayList<>(p.villagers());
        villagers.sort(Comparator.comparingLong(p::arrived));
        List<Trace.Pay> pays = new ArrayList<>();
        List<Owed> owed = new ArrayList<>();
        for (V v : villagers) {
            owed.add(owed(perDay(p.workHours(v), p.farmWorked(v), p.studyWorked(v), r.hunger()), mv, made(p, villagers, v), p.meals(v), p.given(v), r));
        }
        List<List<Due>> dues = dues(p, villagers, owed);
        for (int i = 0; i < villagers.size(); i++) {
            V v = villagers.get(i);
            PayState ps = p.pay(v);
            double[] payBefore = ps.pay().clone(), mealsHad = p.meals(v);
            double made = made(p, villagers, v);
            double[] hours = p.workHours(v);
            long farmWorked = p.farmWorked(v), studyWorked = p.studyWorked(v);
            Owed o = owed.get(i);
            String prof = p.profession(v);
            double basket = 0;
            List<Trace.BasketLine> lines = new ArrayList<>();
            if (prof != null) {
                for (Due due : dues.get(i)) {
                    Line line = due.line;
                    int got = p.take(v, line.item(), due.may);
                    if (got < 0) continue;
                    double each = p.value(line.item());
                    boolean wanted = p.wanted(prof, line.item());
                    basket += got * each * (wanted ? 1 : r.unwantedFactor());
                    lines.add(new Trace.BasketLine(line.item(), line.count(), got, each, wanted));
                }
            }
            double ratio = Market.payRatio(o.meals() + basket, o.going(), r.payCap());
            ps.setPay(Loyalty.remember(ps.pay(), ratio, r.payHistory()));
            ps.setSlip(o.going(), o.meals(), basket);
            pays.add(new Trace.Pay(p.id(v), p.arrived(v), prof, hours[0], hours[1], farmWorked, studyWorked, made, mealsHad,
                    o.perDay(), o.subsistence(), o.going(), o.meals(), lines, basket, ratio, payBefore, ps.pay().clone()));
        }
        Trace.Payday out = new Trace.Payday(time, settlement, new Trace.MealValue(drawnValue, drawnMeals, !(drawnMeals > DRAWN_MIN), mv),
                pays);
        if (probe.enabled()) probe.emit(out);
        return out;
    }
}
