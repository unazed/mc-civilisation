package dev.concord.sim.econ;

import dev.concord.sim.Hunger;
import dev.concord.sim.Loyalty;
import dev.concord.sim.Market;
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
        State st = new State(h.hunger(), h.accrued(), h.updated(), h.farmMark(), h.studyMark(), -1);
        Capture c = new Capture();
        HungerModule.accrue(st, h.time(), h.farm(), h.study(), set.hunger(), c, h.settlement(), h.villager());
        exact(h, c.only());
    }

    // ---- sittings ----

    private void due(Trace.Due d) {
        Meals meals = new Meals(d.hourBefore(), -1, 0, "fair", "cheapest");
        Map<Trace.Candidate, State> states = new HashMap<>();
        for (Trace.Candidate c : d.villagers()) states.put(c, new State(0, 0, -1, 0, 0, c.lastSitting()));
        VillagerAccess<Trace.Candidate> access = new VillagerAccess<>() {
            public String id(Trace.Candidate c) {
                return c.villager();
            }

            public long arrived(Trace.Candidate c) {
                return 0;
            }

            public HungerState hunger(Trace.Candidate c) {
                return states.get(c);
            }

            public int workMask(Trace.Candidate c) {
                return c.workMask();
            }

            public double[] meals(Trace.Candidate c) {
                return new double[0];
            }

            public void setMeals(Trace.Candidate c, double[] m) {
            }
        };
        Capture cap = new Capture();
        Sittings.due(meals, new Sittings.Clock(d.hourAfter(), d.time(), d.daylight(), d.every(), set.dayStart(), set.midMealHours()),
                d.villagers(), access, cap, d.settlement());
        exact(d, cap.only());
    }

    private void sitting(Trace.Sitting s) {
        Meals meals = new Meals(0, s.carryRaw(), s.carryPoints(), s.portioning(), s.foodOrder());
        Map<Trace.Diner, State> states = new HashMap<>();
        for (Trace.Diner d : s.diners()) states.put(d, new State(d.hunger(), d.accrued(), -1, 0, 0, -1));
        VillagerAccess<Trace.Diner> access = new VillagerAccess<>() {
            public String id(Trace.Diner d) {
                return d.villager();
            }

            public long arrived(Trace.Diner d) {
                return s.time() - d.tenure();
            }

            public HungerState hunger(Trace.Diner d) {
                return states.get(d);
            }

            public int workMask(Trace.Diner d) {
                return 0;
            }

            public double[] meals(Trace.Diner d) {
                return new double[]{d.fedAvg()}; // a history whose average is what the sitting saw
            }

            public void setMeals(Trace.Diner d, double[] m) {
            }
        };
        FoodStore store = new FoodStore() {
            int next;

            public List<Trace.Food> lots() {
                return s.foods();
            }

            public Taken take(int lot, int n) {
                Trace.Food f = s.foods().get(lot);
                if (next >= s.draws().size()) {
                    problem(s, "a draw of " + n + " " + f.item() + " that wasn't recorded");
                    return new Taken(0, Double.NaN);
                }
                Trace.Draw dr = s.draws().get(next++);
                if (dr.stockpile() != f.stockpile() || !dr.item().equals(f.item()) || dr.need() != n) {
                    problem(s, "drew " + n + " " + f.item() + " from stockpile " + f.stockpile() + ", recorded " + dr.need() + " "
                            + dr.item() + " from stockpile " + dr.stockpile());
                }
                return new Taken(dr.got(), dr.value());
            }
        };
        Capture cap = new Capture();
        Sittings.sit(meals, new Sittings.Rules(s.time(), set.hunger(), set.mealPoints(), set.mealHistory()), s.diners(), access, store,
                cap, s.settlement());
        exact(s, cap.only());
    }

    private void harvest(Trace.Harvest h) {
        List<String> expected = new ArrayList<>();
        for (Trace.Weighted w : h.drops()) expected.add(w.key());
        if (expected.size() > 1) expected.remove(h.seed());
        List<String> counted = new ArrayList<>();
        for (Trace.Weighted w : h.counted()) counted.add(w.key());
        if (!expected.equals(counted)) problem(h, "counted: expected " + expected + ", recorded " + counted);
    }

    // ---- replaying through the modules ----

    /** A villager's hunger, standing in for the game's. */
    static final class State implements HungerState {
        double hunger, accrued;
        long updated, farmMark, studyMark, lastSitting;

        State(double hunger, double accrued, long updated, long farmMark, long studyMark, long lastSitting) {
            this.hunger = hunger;
            this.accrued = accrued;
            this.updated = updated;
            this.farmMark = farmMark;
            this.studyMark = studyMark;
            this.lastSitting = lastSitting;
        }

        public double hunger() {
            return hunger;
        }

        public void setHunger(double h) {
            hunger = h;
        }

        public double accrued() {
            return accrued;
        }

        public void setAccrued(double a) {
            accrued = a;
        }

        public long updated() {
            return updated;
        }

        public long farmMark() {
            return farmMark;
        }

        public long studyMark() {
            return studyMark;
        }

        public void mark(long u, long f, long s) {
            updated = u;
            farmMark = f;
            studyMark = s;
        }

        public long lastSitting() {
            return lastSitting;
        }

        public void setLastSitting(long t) {
            lastSitting = t;
        }
    }

    /** A settlement's meal state, standing in for the game's. */
    static final class Meals implements SettlementMeals {
        long hourIndex;
        double carryServings, carryPoints;
        final String portioning, foodOrder;

        Meals(long hourIndex, double carryServings, double carryPoints, String portioning, String foodOrder) {
            this.hourIndex = hourIndex;
            this.carryServings = carryServings;
            this.carryPoints = carryPoints;
            this.portioning = portioning;
            this.foodOrder = foodOrder;
        }

        public long hourIndex() {
            return hourIndex;
        }

        public void setHourIndex(long i) {
            hourIndex = i;
        }

        public double carryServings() {
            return carryServings;
        }

        public void setCarryServings(double s) {
            carryServings = s;
        }

        public double carryPoints() {
            return carryPoints;
        }

        public void setCarryPoints(double p) {
            carryPoints = p;
        }

        public String portioning() {
            return portioning;
        }

        public String foodOrder() {
            return foodOrder;
        }
    }

    /** Keeps what a module emitted. */
    static final class Capture implements Probe {
        final List<Trace> traces = new ArrayList<>();

        public boolean enabled() {
            return true;
        }

        public void emit(Trace t) {
            traces.add(t);
        }

        Trace only() {
            return traces.size() == 1 ? traces.get(0) : null;
        }
    }

    /** The module must have emitted exactly the recorded step, to the bit. */
    private void exact(Trace recorded, Trace produced) {
        if (produced == null) {
            problem(recorded, "the module emitted nothing (or more than one record)");
            return;
        }
        String a = TraceCodec.line(recorded), b = TraceCodec.line(produced);
        if (a.equals(b)) return;
        problem(recorded, "differs at " + firstDifference("", Json.parse(a), Json.parse(b)));
    }

    @SuppressWarnings("unchecked")
    private static String firstDifference(String path, Object a, Object b) {
        if (a instanceof Map<?, ?> ma && b instanceof Map<?, ?> mb) {
            for (Object k : ma.keySet()) {
                String d = firstDifference(path + "." + k, ma.get(k), mb.get(k));
                if (d != null) return d;
            }
            return null;
        }
        if (a instanceof List<?> la && b instanceof List<?> lb) {
            for (int i = 0; i < Math.max(la.size(), lb.size()); i++) {
                if (i >= la.size() || i >= lb.size()) return path + "[" + i + "]: lengths " + la.size() + " vs " + lb.size();
                String d = firstDifference(path + "[" + i + "]", la.get(i), lb.get(i));
                if (d != null) return d;
            }
            return null;
        }
        return java.util.Objects.equals(a, b) ? null : path + ": recorded " + a + ", module " + b;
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
