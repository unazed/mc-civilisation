package dev.concord.sim.econ;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Replays recorded economy steps through the modules and lists every step whose output differs.
 * Each step is rebuilt from its record (state stand-ins, the game's iteration order where it goes
 * into sums) and must come out byte for byte as recorded; rows the game produced in hash order are
 * compared by item. Harvests are only checked for what counted as output.
 */
final class Replay {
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
            case Trace.BirthCheck b -> birthCheck(b);
            case Trace.Born b -> born(b);
            case Trace.TravelDay td -> travel(td);
            case Trace.Drew d -> {
            }
        }
    }

    private void problem(Trace t, String what) {
        problems.add(t.getClass().getSimpleName() + " @" + t.time() + ": " + what);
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

            public int meal(Trace.Candidate c) {
                return set.mealHours() ? c.meal() : -1;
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
        exact(set.mealHours() ? d : withoutMeals(d), cap.only());
    }

    /** A trace from before meal hours: its candidates read back with meal 0; the module says -1 (none). */
    private static Trace.Due withoutMeals(Trace.Due d) {
        List<Trace.Candidate> cs = new ArrayList<>();
        for (Trace.Candidate c : d.villagers()) cs.add(new Trace.Candidate(c.villager(), c.workMask(), c.slots(), c.lastSitting(), c.due(), -1));
        return new Trace.Due(d.time(), d.settlement(), d.hourBefore(), d.hourAfter(), d.daylight(), d.every(), cs);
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
    // ---- births ----

    private void birthCheck(Trace.BirthCheck b) {
        Capture cap = new Capture();
        int[] days = {b.streakBefore()};
        double[] first = {b.firstBefore()};
        BirthModule.Streak streak = new BirthModule.Streak() {
            public int days() {
                return days[0];
            }

            public double first() {
                return first[0];
            }

            public void set(int d, double f) {
                days[0] = d;
                first[0] = f;
            }
        };
        List<BirthModule.Adult> adults = new ArrayList<>();
        for (Trace.Prospect p : b.prospects()) {
            adults.add(new BirthModule.Adult() {
                public String id() {
                    return p.villager();
                }

                public double foresight() {
                    return p.foresight();
                }

                public double optimism() {
                    return p.optimism();
                }

                public double loyalty() {
                    return p.loyalty();
                }

                public long restUntil() {
                    return p.restUntil();
                }

                public void expect(long due) {
                }
            });
        }
        BirthModule.close(streak, b.servings(), b.perDay(), b.population(), adults, b.rules(), dice(b, b.draws()), b.time(),
                b.settlement(), b.day(), cap);
        exact(b, cap.only());
    }

    private void born(Trace.Born b) {
        Capture cap = new Capture();
        BirthModule.born(b.parent(), b.parentForesight(), b.parentOptimism(), dice(b, b.draws()), b.rules(), b.time(),
                b.settlement(), b.child(), cap);
        exact(b, cap.only());
    }

    private void travel(Trace.TravelDay t) {
        Capture cap = new Capture();
        TravelModule.day(t.legs(), t.rules(), t.walking(), dice(t, t.draws()), t.time(), t.settlement(), t.villager(), cap);
        exact(t, cap.only());
    }

    /** The recorded draws in order; asking for more than were recorded is a problem. */
    private BirthModule.Dice dice(Trace t, double[] draws) {
        int[] i = {0};
        return () -> {
            if (i[0] < draws.length) return draws[i[0]++];
            problem(t, "drew more than the " + draws.length + " recorded draws");
            return 0;
        };
    }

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

    /** Rows that came from hash-ordered sets are compared by item (the modules now emit them sorted). */
    private static Trace.DemandClose sorted(Trace.DemandClose d) {
        List<Trace.DemandRow> rows = new ArrayList<>(d.rows());
        rows.sort(Comparator.comparing(Trace.DemandRow::item));
        return new Trace.DemandClose(d.time(), d.settlement(), d.day(), d.weight(), rows);
    }

    private static Trace.ColonyClose sorted(Trace.ColonyClose c) {
        List<Trace.LabourRow> rows = new ArrayList<>(c.labour());
        rows.sort(Comparator.comparing(Trace.LabourRow::item));
        return new Trace.ColonyClose(c.time(), c.colony(), c.day(), c.first(), c.weight(), c.farms(), rows, c.perPoint(), c.values(),
                c.crops() == null ? List.of() : c.crops());
    }

    private static Trace.StockHour sorted(Trace.StockHour h) {
        List<Trace.AvgRow> avg = new ArrayList<>(h.averages());
        avg.sort(Comparator.comparing(Trace.AvgRow::item));
        List<Trace.SampleRow> samples = new ArrayList<>(h.samples());
        samples.sort(Comparator.comparing(Trace.SampleRow::item));
        return new Trace.StockHour(h.time(), h.settlement(), h.hour(), h.weight(), avg, samples);
    }

    private void demand(Trace.DemandClose d) {
        Map<String, double[]> demand = new HashMap<>(), today = new HashMap<>();
        for (Trace.DemandRow r : d.rows()) {
            if (r.before() != null) demand.put(r.item(), r.before().clone());
            if (r.today() != null) today.put(r.item(), r.today().clone());
        }
        Capture cap = new Capture();
        MarketModule.closeDemand(demand, today, d.weight(), cap, d.time(), d.settlement(), d.day());
        exact(sorted(d), cap.only());
    }

    private void colony(Trace.ColonyClose c) {
        Books books = new Books(c);
        Capture cap = new Capture();
        LabourModule.close(books, c.day(), c.weight(), cap, c.time(), c.colony());
        exact(sorted(c), cap.only());
    }

    /** A villager's value made, standing in for the game's. */
    static final class Value implements ValueState {
        double made, today, points;

        Value(double made, double today, double points) {
            this.made = made;
            this.today = today;
            this.points = points;
        }

        public double valueMade() {
            return made;
        }

        public void setValueMade(double v) {
            made = v;
        }

        public double valueToday() {
            return today;
        }

        public void setValueToday(double v) {
            today = v;
        }

        public double pointsToday() {
            return points;
        }

        public void setPointsToday(double p) {
            points = p;
        }
    }

    static final class Farm implements FarmLog {
        final double ticks;
        final Map<UUID, Double> weight = new LinkedHashMap<>();
        final Map<String, double[]> crops = new LinkedHashMap<>();

        final Map<String, Map<String, Double>> inputs = new LinkedHashMap<>();
        final Map<String, Double> used = new LinkedHashMap<>();
        boolean keeps;

        public Map<String, Map<String, Double>> inputs() {
            return inputs;
        }

        public Map<String, Double> used() {
            return used;
        }

        public boolean keeps() {
            return keeps;
        }

        Farm(double ticks) {
            this.ticks = ticks;
        }

        public double ticks() {
            return ticks;
        }

        public Map<UUID, Double> weight() {
            return weight;
        }

        public Map<String, double[]> crops() {
            return crops;
        }
    }

    /**
     * A colony's books rebuilt from its close: farms and workers in the order the game walked them
     * (that order goes into sums), today's research as it stood, and labour per unit as the game
     * works it out for anything villagers made (the recorded value otherwise: recipes and base values).
     */
    final class Books implements ColonyLabour {
        final Trace.ColonyClose c;
        long day;
        final Map<String, double[]> labour = new HashMap<>(), today = new HashMap<>();
        final Map<Long, Farm> farms = new LinkedHashMap<>();
        final Map<Long, Map<String, Double>> mix = new HashMap<>();
        final Map<String, Double> recorded = new HashMap<>();
        final Map<UUID, Value> values = new HashMap<>();
        final List<UUID> villagers = new ArrayList<>();

        Books(Trace.ColonyClose c) {
            this.c = c;
            day = c.first() ? -1 : c.day() - 1;
            Set<String> fromFarms = new HashSet<>();
            for (Trace.FarmDay f : c.farms()) {
                Farm farm = new Farm(f.ticks());
                for (Trace.Weighted w : f.workers()) farm.weight.put(UUID.fromString(w.key()), w.weight());
                for (Trace.CropRow cr : f.crops()) {
                    farm.crops.put(cr.item(), new double[]{cr.load(), cr.units()});
                    recorded.putIfAbsent(cr.item(), cr.labour());
                    fromFarms.add(cr.item());
                }
                farms.put(f.farm(), farm);
                Map<String, Double> shares = new LinkedHashMap<>();
                double total = 0;
                for (Trace.Weighted w : f.shares()) {
                    shares.put(w.key(), w.weight());
                    total += w.weight();
                }
                if (total > 0) fromFarms.addAll(shares.keySet());
                // Shares that are just the harvests' loads go through the module's fallback; a mix's shares are the mix.
                Map<String, Double> loads = new LinkedHashMap<>();
                for (Trace.CropRow cr : f.crops()) loads.put(cr.item(), cr.load());
                mix.put(f.farm(), new ArrayList<>(shares.entrySet()).equals(new ArrayList<>(loads.entrySet())) ? Map.of() : shares);
            }
            for (Trace.LabourRow r : c.labour()) {
                if (r.before() != null) labour.put(r.item(), r.before().clone());
                if (r.today() != null && !fromFarms.contains(r.item())) today.put(r.item(), r.today().clone());
            }
            for (Trace.ValueRow v : c.values()) {
                UUID id = UUID.fromString(v.villager());
                villagers.add(id);
                values.put(id, new Value(v.before(), 0, v.points()));
            }
        }

        public long day() {
            return day;
        }

        public void setDay(long d) {
            day = d;
        }

        public Map<String, double[]> labour() {
            return labour;
        }

        public Map<String, double[]> today() {
            return today;
        }

        public Map<Long, Farm> farms() {
            return farms;
        }

        public boolean crop(String item) {
            return c.crops() != null && c.crops().contains(item);
        }

        public Map<String, Double> mixShares(long farm) {
            return mix.getOrDefault(farm, Map.of());
        }

        public double labourOf(String item) {
            double[] l = labour.get(item);
            if (LabourModule.worked(l)) return l[0] / l[1];
            if (item.equals(LabourModule.RESEARCH)) return 0;
            Double r = recorded.get(item);
            if (r == null) {
                problem(c, "labour of " + item + " asked for, none recorded");
                return Double.NaN;
            }
            return r;
        }

        public void labourChanged() {
        }

        public List<UUID> villagers() {
            return villagers;
        }

        public ValueState value(UUID villager) {
            return values.computeIfAbsent(villager, k -> new Value(-1, 0, 0));
        }
    }

    private void payday(Trace.Payday pd) {
        Capture cap = new Capture();
        PayModule.payday(new Pays(pd), new PayModule.Rules(set.hunger(), set.wageShare(), set.unwantedFactor(), set.payCap(),
                set.payHistory()), pd.time(), pd.settlement(), cap);
        exact(pd, cap.only());
    }

    static final class Pay implements PayState {
        double[] pay;
        final double valueMade;

        Pay(double[] pay, double valueMade) {
            this.pay = pay;
            this.valueMade = valueMade;
        }

        public double[] pay() {
            return pay;
        }

        public void setPay(double[] p) {
            pay = p;
        }

        public double valueMade() {
            return valueMade;
        }

        public void setSlip(double going, double meals, double basket) {
        }
    }

    /** A payday rebuilt from its record: wage baskets by profession, and each wage draw's yield and value in the order drawn. */
    final class Pays implements Payroll<Trace.Pay> {
        final Trace.Payday pd;
        final Map<Trace.Pay, Pay> states = new HashMap<>();
        final Map<String, List<PayModule.Line>> wages = new HashMap<>();
        final java.util.ArrayDeque<Trace.BasketLine> draws = new java.util.ArrayDeque<>();
        Trace.BasketLine current;

        Pays(Trace.Payday pd) {
            this.pd = pd;
            for (Trace.Pay p : pd.pays()) {
                states.put(p, new Pay(p.payBefore().clone(), p.valueMade()));
                if (p.profession() == null) continue;
                List<PayModule.Line> lines = new ArrayList<>();
                for (Trace.BasketLine b : p.basket()) lines.add(new PayModule.Line(b.item(), b.count()));
                wages.putIfAbsent(p.profession(), lines);
                draws.addAll(p.basket());
            }
        }

        public double drawnValue() {
            return pd.mealValue().drawnValue();
        }

        public double drawnMeals() {
            return pd.mealValue().drawnMeals();
        }

        public double storeMealValue() {
            if (!pd.mealValue().fromStore()) problem(pd, "meal value taken from the store with meals drawn today");
            return pd.mealValue().value();
        }

        public List<Trace.Pay> villagers() {
            return pd.pays();
        }

        public String id(Trace.Pay p) {
            return p.villager();
        }

        public long arrived(Trace.Pay p) {
            return p.arrived();
        }

        public PayState pay(Trace.Pay p) {
            return states.get(p);
        }

        public double[] meals(Trace.Pay p) {
            return p.meals();
        }

        public String profession(Trace.Pay p) {
            return p.profession();
        }

        public double[] workHours(Trace.Pay p) {
            return new double[]{p.farmHours(), p.studyHours()};
        }

        public long farmWorked(Trace.Pay p) {
            return p.farmWorked();
        }

        public long studyWorked(Trace.Pay p) {
            return p.studyWorked();
        }

        public List<PayModule.Line> wages(String profession) {
            return wages.getOrDefault(profession, List.of());
        }

        public int take(String item, int count) {
            current = draws.poll();
            if (current == null || !current.item().equals(item) || current.count() != count) {
                problem(pd, "a wage draw of " + count + " " + item + " that wasn't recorded");
                current = null;
                return 0;
            }
            return current.got();
        }

        public double value(String item) {
            return current == null ? Double.NaN : current.value();
        }

        public boolean wanted(String profession, String item) {
            return current != null && current.wanted();
        }
    }

    // ---- hourly ----

    private void stockHour(Trace.StockHour sh) {
        Map<String, Double> avg = new HashMap<>();
        Map<String, Long> stock = new HashMap<>();
        Map<String, double[]> demand = new HashMap<>();
        for (Trace.AvgRow r : sh.averages()) {
            if (!Double.isNaN(r.before())) avg.put(r.item(), r.before());
            if (r.now() != 0) stock.put(r.item(), (long) r.now());
            if (r.demanded()) demand.put(r.item(), new double[3]);
        }
        List<Trace.AvgRow> rows = new ArrayList<>();
        MarketModule.averageStock(avg, stock, demand, rows);
        List<Trace.SampleRow> samples = new ArrayList<>();
        for (Trace.SampleRow r : sh.samples()) {
            double average = MarketModule.smoothedStock(avg, Map.of(r.item(), (long) r.stock()), r.item());
            samples.add(new Trace.SampleRow(r.item(), r.stock(), average, r.demand(), r.labour(),
                    MarketModule.scarcity(r.item(), average, r.demand(), set.market())));
        }
        samples.sort(Comparator.comparing(Trace.SampleRow::item));
        exact(sorted(sh), new Trace.StockHour(sh.time(), sh.settlement(), sh.hour(), MarketModule.STOCK_WEIGHT, rows, samples));
    }
}
