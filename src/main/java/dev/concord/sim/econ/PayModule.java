package dev.concord.sim.econ;

import dev.concord.sim.Hunger;
import dev.concord.sim.Loyalty;
import dev.concord.sim.Market;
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
 * going wage goes into their pay history. The longest-serving are paid first.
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
        double subsistence = perDay * mealValue;
        double going = Market.goingWage(subsistence, Math.max(0, valueMade), r.wageShare());
        double paid = Math.min(FED_CAP, Loyalty.foodFactor(meals)) * subsistence;
        return new Owed(perDay, subsistence, going, paid);
    }

    /** Pays everyone; emits the payday when the probe is on and returns it either way. */
    public static <V> Trace.Payday payday(Payroll<V> p, Rules r, long time, String settlement, Probe probe) {
        double drawnValue = p.drawnValue(), drawnMeals = p.drawnMeals();
        double mv = mealValue(drawnValue, drawnMeals, p::storeMealValue);
        List<V> villagers = new ArrayList<>(p.villagers());
        villagers.sort(Comparator.comparingLong(p::arrived));
        List<Trace.Pay> pays = new ArrayList<>();
        for (V v : villagers) {
            PayState ps = p.pay(v);
            double[] payBefore = ps.pay().clone(), mealsHad = p.meals(v);
            double[] hours = p.workHours(v);
            long farmWorked = p.farmWorked(v), studyWorked = p.studyWorked(v);
            Owed o = owed(perDay(hours, farmWorked, studyWorked, r.hunger()), mv, ps.valueMade(), mealsHad, r);
            String prof = p.profession(v);
            double basket = 0;
            List<Trace.BasketLine> lines = new ArrayList<>();
            if (prof != null) {
                for (Line line : p.wages(prof)) {
                    int got = p.take(v, line.item(), line.count());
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
            pays.add(new Trace.Pay(p.id(v), p.arrived(v), prof, hours[0], hours[1], farmWorked, studyWorked, ps.valueMade(), mealsHad,
                    o.perDay(), o.subsistence(), o.going(), o.meals(), lines, basket, ratio, payBefore, ps.pay().clone()));
        }
        Trace.Payday out = new Trace.Payday(time, settlement, new Trace.MealValue(drawnValue, drawnMeals, !(drawnMeals > DRAWN_MIN), mv),
                pays);
        if (probe.enabled()) probe.emit(out);
        return out;
    }
}
