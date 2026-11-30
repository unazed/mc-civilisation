package dev.concord.sim.econ;

import dev.concord.sim.Hunger;
import dev.concord.sim.Loyalty;
import dev.concord.sim.Market;
import dev.concord.sim.Portioning;
import dev.concord.sim.Techs;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Recomputes recorded economy steps from their inputs and lists every output that differs. This is
 * the behaviour the economy has now, written against the trace: when the economy's logic moves
 * into modules, recorded traces must still replay with no problems.
 */
final class Replay {
    private static final double TOLERANCE = 1e-9;
    private static final String RESEARCH = "concord:research";

    private Trace.Settings set;
    final List<String> problems = new ArrayList<>();
    final Map<String, Integer> counts = new HashMap<>();

    Replay(Trace.Settings settings) {
        this.set = settings;
    }

    void check(Trace t) {
        counts.merge(t.getClass().getSimpleName(), 1, Integer::sum);
        switch (t) {
            case Trace.Start s -> set = s.settings();
            case Trace.HungerStep h -> hunger(h);
            case Trace.Due d -> due(d);
            case Trace.Sitting s -> sitting(s);
            case Trace.Harvest h -> harvest(h);
            case Trace.DemandClose d -> demand(d);
            case Trace.ColonyClose c -> colony(c);
            case Trace.Payday p -> payday(p);
            case Trace.StockHour s -> stockHour(s);
            case Trace.Drew d -> {
            }
        }
    }

    private void problem(Trace t, String what) {
        problems.add(t.getClass().getSimpleName() + " @" + t.time() + ": " + what);
    }

    private void same(Trace t, String what, double expected, double actual) {
        if (Double.isNaN(expected) && Double.isNaN(actual)) return;
        if (Double.isInfinite(expected) && expected == actual) return;
        if (Math.abs(expected - actual) <= TOLERANCE * Math.max(1, Math.abs(expected))) return;
        problem(t, what + ": expected " + expected + ", recorded " + actual);
    }

    private void sameArray(Trace t, String what, double[] expected, double[] actual) {
        if (expected == null || actual == null) {
            if (expected != actual) problem(t, what + ": expected " + (expected == null ? "none" : "values") + ", recorded "
                    + (actual == null ? "none" : "values"));
            return;
        }
        if (expected.length != actual.length) {
            problem(t, what + ": expected " + expected.length + " values, recorded " + actual.length);
            return;
        }
        for (int i = 0; i < expected.length; i++) same(t, what + "[" + i + "]", expected[i], actual[i]);
    }

    // ---- hunger ----

    private void hunger(Trace.HungerStep h) {
        Hunger.Params p = set.hunger();
        double hunger = h.hunger(), accrued = h.accrued();
        if (h.updated() >= 0 && h.time() - h.updated() <= 2000 && h.time() > h.updated()) {
            long elapsed = h.time() - h.updated();
            long df = Math.max(0, Math.min(elapsed, h.farm() - h.farmMark()));
            long ds = Math.max(0, Math.min(elapsed - df, h.study() - h.studyMark()));
            long free = elapsed - df - ds;
            double more = Hunger.amount(df / 1000.0, ds / 1000.0, free / 1000.0,
                    Techs.skill(h.farm()).multiplier, Techs.skill(h.study()).multiplier, p);
            hunger = Hunger.bound(hunger + more, p);
            accrued = Math.min(p.cap(), accrued + more);
        }
        same(h, h.villager() + " hunger", hunger, h.hungerAfter());
        same(h, h.villager() + " accrued", accrued, h.accruedAfter());
    }

    // ---- sittings ----

    private void due(Trace.Due d) {
        Set<Integer> hours = new HashSet<>();
        if (d.hourBefore() != Long.MIN_VALUE && d.hourAfter() > d.hourBefore()) {
            for (long i = Math.max(d.hourBefore() + 1, d.hourAfter() - 23); i <= d.hourAfter(); i++) {
                hours.add((int) Math.floorMod(i + 6, 24L));
            }
        }
        for (Trace.Candidate c : d.villagers()) {
            List<Integer> slots = Hunger.slots(c.workMask(), set.dayStart(), 18, set.midMealHours());
            if (!slots.equals(c.slots())) problem(d, c.villager() + " slots: expected " + slots + ", recorded " + c.slots());
            boolean due = false;
            for (int s : slots) due |= hours.contains(s);
            if (!d.daylight() && c.lastSitting() >= 0 && c.lastSitting() <= d.time() && d.time() - c.lastSitting() >= d.every()) {
                due = true;
            }
            if (due != c.due()) problem(d, c.villager() + " due: expected " + due + ", recorded " + c.due());
        }
    }

    private void sitting(Trace.Sitting s) {
        Hunger.Params p = set.hunger();
        List<Trace.Diner> eaters = new ArrayList<>();
        for (Trace.Diner d : s.diners()) {
            double want = Hunger.servings(d.accrued(), p);
            same(s, d.villager() + " want", want, d.want());
            same(s, d.villager() + " accrued after", want <= 0 ? d.accrued() : Math.max(-0.5, d.accrued() - want), d.accruedAfter());
            if (want > 0) eaters.add(d);
        }
        if (eaters.isEmpty()) {
            if (!s.draws().isEmpty()) problem(s, "nobody ate but food was drawn");
            return;
        }
        double total = 0;
        double[] wants = new double[eaters.size()];
        long[] tenure = new long[eaters.size()];
        double[] fed = new double[eaters.size()];
        for (int i = 0; i < eaters.size(); i++) {
            wants[i] = eaters.get(i).want();
            tenure[i] = eaters.get(i).tenure();
            fed[i] = eaters.get(i).fedAvg();
            total += wants[i];
        }
        double servings = s.carryRaw() < 0 ? s.carryPoints() / set.mealPoints() : s.carryRaw();
        same(s, "carried servings", servings, s.carryServings());
        double points = s.carryPoints();

        List<Trace.Food> foods = new ArrayList<>(s.foods());
        foods.sort(s.foodOrder().equals("filling")
                ? Comparator.comparingDouble((Trace.Food f) -> -f.points())
                : Comparator.comparingDouble(Trace.Food::plainness).thenComparingDouble(Trace.Food::points));
        int k = 0;
        for (Trace.Food f : foods) {
            if (servings >= total - 1e-9) break;
            int need = (int) Math.min(f.count(), Math.ceil((total - servings) * f.portion() - 1e-9));
            if (need <= 0) continue;
            if (k >= s.draws().size()) {
                problem(s, "expected a draw of " + need + " " + f.item() + " from stockpile " + f.stockpile() + ", none recorded");
                return;
            }
            Trace.Draw dr = s.draws().get(k++);
            if (dr.stockpile() != f.stockpile() || !dr.item().equals(f.item()) || dr.need() != need) {
                problem(s, "draw " + (k - 1) + ": expected " + need + " " + f.item() + " from stockpile " + f.stockpile()
                        + ", recorded " + dr.need() + " " + dr.item() + " from stockpile " + dr.stockpile());
                return;
            }
            if (dr.got() <= 0) continue;
            servings += dr.got() / f.portion();
            points += dr.got() * f.points();
        }
        if (k != s.draws().size()) problem(s, "expected " + k + " draws, recorded " + s.draws().size());
        same(s, "servings", servings, s.servings());
        same(s, "points", points, s.points());

        double[] share = Portioning.splitWants(s.portioning(), tenure, fed, wants, servings);
        double perServing = servings > 0 ? points / servings : 0;
        double given = 0;
        for (int i = 0; i < eaters.size(); i++) {
            Trace.Diner d = eaters.get(i);
            double meals = share[i] * perServing / set.mealPoints();
            same(s, d.villager() + " share", share[i], d.share());
            same(s, d.villager() + " meals", meals, d.meals());
            same(s, d.villager() + " score", Hunger.fed(meals, wants[i]), d.score());
            same(s, d.villager() + " hunger after", Math.max(p.floor(), d.hunger() - meals), d.hungerAfter());
            given += share[i];
        }
        double left = Math.max(0, servings - given);
        same(s, "left servings", left, s.leftServings());
        same(s, "left points", left * perServing, s.leftPoints());
    }

    private void harvest(Trace.Harvest h) {
        List<String> expected = new ArrayList<>();
        for (Trace.Weighted w : h.drops()) expected.add(w.key());
        if (expected.size() > 1) expected.remove(h.seed());
        List<String> counted = new ArrayList<>();
        for (Trace.Weighted w : h.counted()) counted.add(w.key());
        if (!expected.equals(counted)) problem(h, "counted: expected " + expected + ", recorded " + counted);
    }

    // ---- days closing ----

    private void demand(Trace.DemandClose d) {
        double w = d.weight();
        for (Trace.DemandRow r : d.rows()) {
            double[] t = r.today() == null ? new double[3] : r.today();
            double[] next = new double[3];
            for (int i = 0; i < 3; i++) next[i] = r.before() == null ? t[i] : Market.blend(r.before()[i], t[i], w, false);
            boolean drop = next[0] + next[1] + next[2] < 1e-3;
            sameArray(d, r.item() + " demand", drop ? null : next, r.after());
        }
    }

    private void colony(Trace.ColonyClose c) {
        if (c.first()) return;
        double w = c.weight();
        Map<String, double[]> fromFarms = new HashMap<>();
        Map<String, Double> made = new HashMap<>();
        for (Trace.FarmDay f : c.farms()) {
            double hours = f.ticks() / 1000.0;
            double total = 0;
            for (Trace.Weighted s : f.shares()) total += s.weight();
            if (total > 0) {
                for (Trace.Weighted s : f.shares()) fromFarms.computeIfAbsent(s.key(), k -> new double[2])[0] += hours * s.weight() / total;
            }
            double value = 0;
            for (Trace.CropRow cr : f.crops()) {
                fromFarms.computeIfAbsent(cr.item(), k -> new double[2])[1] += cr.units();
                value += cr.units() * cr.labour();
            }
            same(c, "farm " + f.farm() + " value", value, f.value());
            double weights = 0;
            for (Trace.Weighted x : f.workers()) weights += x.weight();
            if (weights <= 0) continue;
            for (Trace.Weighted x : f.workers()) made.merge(x.key(), f.value() * x.weight() / weights, Double::sum);
        }
        for (Trace.LabourRow r : c.labour()) {
            if (!r.item().equals(RESEARCH)) {
                sameArray(c, r.item() + " labour today", fromFarms.get(r.item()), r.today());
            }
            double[] t = r.today() == null ? new double[2] : r.today();
            double[] next = r.before() == null ? t.clone()
                    : new double[]{Market.blend(r.before()[0], t[0], w, false), Market.blend(r.before()[1], t[1], w, false)};
            boolean drop = next[0] < 1e-4 && next[1] < 1e-4;
            sameArray(c, r.item() + " labour", drop ? null : next, r.after());
        }
        for (Trace.ValueRow v : c.values()) {
            same(c, v.villager() + " value from farms", made.getOrDefault(v.villager(), 0.0), v.fromFarms());
            double today = v.fromFarms() + v.points() * c.perPoint();
            same(c, v.villager() + " value made", Market.blend(v.before(), today, w, v.before() < 0), v.after());
        }
    }

    private void payday(Trace.Payday pd) {
        Trace.MealValue mv = pd.mealValue();
        if (mv.drawnMeals() > 0.05) {
            if (mv.fromStore()) problem(pd, "meal value from the store with meals drawn today");
            same(pd, "meal value", mv.drawnValue() / mv.drawnMeals(), mv.value());
        } else if (!mv.fromStore()) {
            problem(pd, "meal value from today's draws with none drawn");
        }
        long last = Long.MIN_VALUE;
        for (Trace.Pay p : pd.pays()) {
            if (p.arrived() < last) problem(pd, p.villager() + " paid before someone who arrived earlier");
            last = p.arrived();
            double perDay = Hunger.perDay(p.farmHours(), p.studyHours(), Techs.skill(p.farmWorked()).multiplier,
                    Techs.skill(p.studyWorked()).multiplier, set.hunger());
            double subsistence = perDay * mv.value();
            double going = Market.goingWage(subsistence, Math.max(0, p.valueMade()), set.wageShare());
            double meals = Math.min(1.2, Loyalty.foodFactor(p.meals())) * subsistence;
            double basket = 0;
            for (Trace.BasketLine b : p.basket()) basket += b.got() * b.value() * (b.wanted() ? 1 : set.unwantedFactor());
            double ratio = Market.payRatio(meals + basket, going, set.payCap());
            same(pd, p.villager() + " meals a day", perDay, p.perDay());
            same(pd, p.villager() + " subsistence", subsistence, p.subsistence());
            same(pd, p.villager() + " going wage", going, p.going());
            same(pd, p.villager() + " meals paid", meals, p.mealsPaid());
            same(pd, p.villager() + " basket", basket, p.basketValue());
            same(pd, p.villager() + " pay", ratio, p.ratio());
            sameArray(pd, p.villager() + " pay history", Loyalty.remember(p.payBefore(), ratio, set.payHistory()), p.payAfter());
        }
    }

    // ---- hourly ----

    private void stockHour(Trace.StockHour sh) {
        Map<String, Double> avg = new HashMap<>();
        for (Trace.AvgRow r : sh.averages()) {
            double next = Double.isNaN(r.before()) ? r.now() : Market.blend(r.before(), r.now(), sh.weight(), false);
            boolean drop = next < 0.01 && r.now() <= 0 && !r.demanded();
            same(sh, r.item() + " average stock", drop ? Double.NaN : next, r.after());
            if (!drop) avg.put(r.item(), next);
        }
        for (Trace.SampleRow r : sh.samples()) {
            same(sh, r.item() + " stock for scarcity", avg.getOrDefault(r.item(), r.stock()), r.average());
            double scarcity = r.item().equals(RESEARCH) ? 1 : Market.scarcity(r.average(), r.demand(), set.market());
            same(sh, r.item() + " scarcity", scarcity, r.scarcity());
        }
    }
}
