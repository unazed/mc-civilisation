package dev.concord.sim.forecast;

import dev.concord.sim.CropMix;
import dev.concord.sim.Fatigue;
import dev.concord.sim.Loyalty;
import dev.concord.sim.Market;
import dev.concord.sim.Patches;
import dev.concord.sim.Techs;
import dev.concord.sim.Timetables;
import dev.concord.sim.econ.ColonyLabour;
import dev.concord.sim.econ.FarmLog;
import dev.concord.sim.econ.FoodStore;
import dev.concord.sim.econ.HungerModule;
import dev.concord.sim.econ.HungerState;
import dev.concord.sim.econ.LabourModule;
import dev.concord.sim.econ.LabourValue;
import dev.concord.sim.econ.MarketModule;
import dev.concord.sim.econ.PayModule;
import dev.concord.sim.econ.PayState;
import dev.concord.sim.econ.Payroll;
import dev.concord.sim.econ.Probe;
import dev.concord.sim.econ.SettlementMeals;
import dev.concord.sim.econ.Sittings;
import dev.concord.sim.econ.Trace;
import dev.concord.sim.econ.ValueState;
import dev.concord.sim.econ.VillagerAccess;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * One run of a forecast. Steps tick by tick in the game's order: every 100 ticks the periodic
 * pass (research, crops growing, farm work, harvests and sowing, productivity), and every tick
 * each settlement's economy (day closes, the hourly stock sample, hunger, sittings), through the
 * same modules the game runs. What the game leaves to vanilla or to bodies walking about is
 * stood in for: crops grow by vanilla's random-tick odds, and a farmer on shift keeps their patch
 * harvested and sown. Job and shift allocation isn't rerun: everyone keeps the hours they had.
 */
final class Run {
    static final String FARMER = "farmer", SCHOLAR = "scholar";
    private static final int PASS = 100;
    private static final String DEFAULT_SEED = "minecraft:wheat_seeds";

    private final Scenario sc;
    private final Trace.Settings set;
    private final Scenario.Rules rules;
    private final Random random;
    private final Probe probe;
    private final Output out;
    private final int index;
    private final long start;
    private final long dayOffset;
    private final List<Event> events;
    private int nextEvent;
    private final Map<String, String> main;
    private final LabourValue.Book book;
    private final List<Colony> colonies = new ArrayList<>();
    private final Map<UUID, Villager> everyone = new HashMap<>();
    private long now;

    Run(Scenario sc, List<Event> events, long seed, Probe probe, Output out, int index) {
        this.sc = sc;
        this.set = sc.economy();
        this.rules = sc.rules();
        this.random = new Random(seed);
        this.probe = probe;
        this.out = out;
        this.index = index;
        this.start = sc.gameTime();
        this.dayOffset = sc.dayTime() - sc.gameTime();
        this.now = sc.gameTime();
        this.main = new HashMap<>(sc.mainCrops());
        this.events = new ArrayList<>(events);
        this.events.sort(Comparator.comparingLong(e -> e.tick(start)));
        this.book = new Book();
        for (Scenario.Colony c : sc.colonies()) colonies.add(new Colony(c));
    }

    // ---- the clock ----

    long now() {
        return now;
    }

    private long dayTime() {
        return sc.daylight() ? now + dayOffset : sc.dayTime();
    }

    private int clockHour() {
        return Timetables.hour(dayTime());
    }

    /** Runs on for this many game ticks. */
    void advance(long ticks) {
        long end = now + ticks;
        while (now < end) {
            now++;
            while (nextEvent < events.size() && events.get(nextEvent).tick(start) <= now) apply(events.get(nextEvent++));
            boolean pass = now % PASS == 0;
            int hour = clockHour();
            if (pass) for (Colony c : colonies) research(c, hour);
            for (Colony c : colonies) {
                for (Settlement s : c.settlements) {
                    if (pass) pass(s, hour);
                    economy(s, pass);
                }
            }
        }
    }

    // ---- the periodic pass ----

    /** A settlement's pass: crops grow, farmers on shift are credited and work their patches, productivity moves. */
    private void pass(Settlement s, int hour) {
        Map<Farm, Map<Villager, List<Plot>>> patches = new LinkedHashMap<>();
        for (Farm f : s.farms.values()) patches.put(f, patches(s, f, hour));
        grow(s, patches);
        for (Villager v : s.villagers) {
            String place = v.place(hour);
            Farm f = place == null ? null : s.farms.get(place);
            if (f == null) continue;
            v.workedFarm += PASS;
            v.workToday += PASS;
            FarmDay fd = s.colony.farms.computeIfAbsent(f.pos, k -> new FarmDay());
            fd.ticks += PASS;
            fd.weight.merge(v.uuid, PASS * Techs.skill(v.workedFarm).multiplier * v.productivity, Double::sum);
        }
        patches.forEach((f, byFarmer) -> byFarmer.forEach((v, plots) -> work(s, f, plots)));
        productivity(s);
    }

    /** Desks: a base rate for the colony plus each desk's best scholar on shift. */
    private void research(Colony c, int hour) {
        double points = rules.researchBase() * PASS / 24000.0;
        double day = rules.fatigue().baselineHours() * 1000;
        for (Settlement s : c.settlements) {
            Map<String, Double> best = new HashMap<>();
            for (Villager v : s.villagers) {
                String w = v.place(hour);
                if (w == null || !s.desks.contains(w)) continue;
                double rate = rules.researchDesk() * Techs.skill(v.workedStudy).multiplier * v.productivity;
                best.merge(w, rate, Math::max);
                v.workedStudy += PASS;
                v.workToday += PASS;
                double[] r = c.today.computeIfAbsent(LabourModule.RESEARCH, k -> new double[2]);
                r[0] += PASS / 1000.0;
                r[1] += rate * PASS / day;
                v.pointsToday += rate * PASS / day;
            }
            for (double rate : best.values()) points += rate * PASS / day;
        }
        c.pool += points;
        c.researchToday += points;
    }

    /** Each farmer's patch at a farm, for the farmers on shift there now (empty when nobody is). */
    private Map<Villager, List<Plot>> patches(Settlement s, Farm f, int hour) {
        List<Villager> workers = new ArrayList<>(), onShift = new ArrayList<>();
        for (Villager v : s.villagers) {
            if (v.hoursAt(f.id) == 0) continue;
            workers.add(v);
            if (f.id.equals(v.place(hour))) onShift.add(v);
        }
        Map<Villager, List<Plot>> out = new LinkedHashMap<>();
        if (onShift.isEmpty()) return out;
        Map<String, Integer> mix = f.mix();
        double empty = Patches.expected(mix);
        List<Patches.Plot> plots = new ArrayList<>();
        for (Plot p : f.plots) {
            if (!p.reachable) continue;
            plots.add(new Patches.Plot(p.key, p.field, p.crop, p.crop.isEmpty() ? empty : Patches.load(p.crop)));
        }
        List<Patches.Farmer> farmers = new ArrayList<>();
        Map<String, Villager> byId = new HashMap<>();
        for (Villager v : workers) {
            double capacity = rules.plotsPerWorker() * Techs.skill(v.workedFarm).multiplier
                    * (v.hoursAt(f.id) / rules.fatigue().baselineHours()) * v.productivity;
            farmers.add(new Patches.Farmer(v.id, capacity));
            byId.put(v.id, v);
        }
        Patches.Result r = Patches.assign(plots, mix, farmers);
        f.untended = r.untended().size();
        for (Villager v : onShift) {
            List<Plot> patch = new ArrayList<>();
            for (Patches.Plot p : r.patches().getOrDefault(v.id, List.of())) patch.add(f.byKey.get(p.pos()));
            out.put(v, patch);
        }
        return out;
    }

    /** The last 100 ticks' random ticks: each crop's stages are a Poisson draw (faster in a farmer's patch while they're there). */
    private void grow(Settlement s, Map<Farm, Map<Villager, List<Plot>>> patches) {
        if (sc.randomTickSpeed() <= 0) return;
        for (Farm f : s.farms.values()) {
            Set<Plot> tended = new HashSet<>();
            for (List<Plot> patch : patches.get(f).values()) tended.addAll(patch);
            double boost = f.growthUntil >= now ? f.growth : 1;
            for (Plot p : f.plots) {
                if (!p.lit || p.crop.isEmpty()) continue;
                Scenario.Crop crop = sc.crops().get(p.crop);
                if (crop == null || p.age >= crop.maxAge()) continue;
                double lambda = Growth.expected(PASS, sc.randomTickSpeed(), p.chance, boost * (tended.contains(p) ? rules.tending() : 1));
                p.age = Math.min(crop.maxAge(), p.age + Growth.poisson(lambda, random));
            }
        }
    }

    /** A farmer on shift works their patch: ripe crops harvested (and the plot sown again), bare plots sown. */
    private void work(Settlement s, Farm f, List<Plot> patch) {
        for (Plot p : patch) {
            if (ripe(p)) harvest(s, f, p);
            else if (p.crop.isEmpty()) plant(s, f, p);
        }
    }

    private boolean ripe(Plot p) {
        Scenario.Crop crop = sc.crops().get(p.crop);
        return crop != null && p.age >= crop.maxAge();
    }

    /** All its drops into the stockpiles (nothing if they wouldn't all fit), logged as the farm's output, then sown again. */
    private void harvest(Settlement s, Farm f, Plot p) {
        Scenario.Crop crop = sc.crops().get(p.crop);
        List<Scenario.Drop> drops = roll(crop);
        if (!s.store.fits(drops)) return;
        String seed = p.crop;
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Scenario.Drop d : drops) if (d.count() > 0) counts.merge(d.item(), d.count(), Integer::sum);
        counts.forEach(s.store::add);
        List<Trace.Weighted> dropped = probe.enabled() ? weighted(counts) : null;
        if (counts.size() > 1) counts.remove(seed);
        if (probe.enabled()) probe.emit(new Trace.Harvest(now, s.id, f.pos, seed, dropped, weighted(counts)));
        s.harvestsToday++;
        if (!counts.isEmpty()) {
            main.putIfAbsent(seed, counts.keySet().iterator().next());
            FarmDay fd = s.colony.farms.computeIfAbsent(f.pos, k -> new FarmDay());
            double load = Patches.load(seed) / counts.size();
            counts.forEach((item, n) -> {
                double[] c = fd.crops.computeIfAbsent(item, k -> new double[2]);
                c[0] += load;
                c[1] += n;
            });
        }
        p.crop = "";
        p.age = 0;
        s.cropChanged(p);
        plant(s, f, p);
    }

    /** One harvest's drops, picked by how often each outcome came up. */
    private List<Scenario.Drop> roll(Scenario.Crop crop) {
        int total = 0;
        for (Scenario.Harvest h : crop.harvests()) total += Math.max(0, h.weight());
        if (total <= 0) return List.of();
        int pick = random.nextInt(total);
        for (Scenario.Harvest h : crop.harvests()) {
            pick -= Math.max(0, h.weight());
            if (pick < 0) return h.drops();
        }
        return List.of();
    }

    /** Sows a bare plot with the crop the mix needs most, a seed from the stockpiles. */
    private void plant(Settlement s, Farm f, Plot p) {
        if (!p.crop.isEmpty()) return;
        Map<String, Integer> mix = f.mix();
        Set<String> seeds = new HashSet<>();
        for (String c : sc.crops().keySet()) if (s.store.count(c) > 0) seeds.add(c);
        String crop = CropMix.choose(mix, f.counts(), f.plots.size(), seeds, random);
        if (crop == null || !sc.crops().containsKey(crop)) return;
        if (s.store.take(crop, 1) <= 0) return;
        s.drew(crop, 1, 2, now, probe);
        p.crop = crop;
        p.age = 0;
        s.cropChanged(p);
    }

    private static List<Trace.Weighted> weighted(Map<String, Integer> m) {
        List<Trace.Weighted> out = new ArrayList<>();
        m.forEach((k, n) -> out.add(new Trace.Weighted(k, n)));
        return out;
    }

    /** Work days roll into fatigue; loyalty and fatigue give each villager's productivity. */
    private void productivity(Settlement s) {
        long day = Math.floorDiv(dayTime(), 24000L);
        for (Villager v : s.villagers) {
            if (v.workDay != day) {
                if (v.workDay >= 0) {
                    double f = Fatigue.afterDay(v.fatigue, v.workToday / 1000.0, rules.fatigue());
                    v.strain = Fatigue.strainAfterDay(v.strain, f, rules.fatigue());
                    v.fatigue = f;
                }
                v.workDay = day;
                v.workToday = 0;
            }
            v.loyalty = loyalty(v);
            v.productivity = Loyalty.productivity(v.loyalty, rules.loyalty()) * Fatigue.efficiency(v.fatigue, rules.fatigue());
        }
    }

    private double loyalty(Villager v) {
        double work = v.employed ? Fatigue.workFactor(v.strain, rules.fatigue()) : 0;
        return Loyalty.Factors.amenitiesMet(Loyalty.foodFactor(v.meals), v.housing, Market.payFactor(v.pay), work).score();
    }

    // ---- each tick: the economy ----

    private void economy(Settlement s, boolean pass) {
        Colony c = s.colony;
        long cday = Math.floorDiv(now - c.offset, 24000L);
        if (c.day != cday) closeColony(c, cday);
        long day = Math.floorDiv(now - s.offset, 24000L);
        if (s.day != day) {
            closeDay(s, s.day >= 0);
            s.day = day;
        }
        long hour = Math.floorDiv(now - s.offset, 1000L);
        if (hour > s.lastHour) {
            s.lastHour = hour;
            sampleHour(s);
        }
        if (pass) {
            for (Villager v : s.villagers) {
                HungerModule.accrue(v, now, v.workedFarm, v.workedStudy, set.hunger(), probe, s.id, probe.enabled() ? v.id : null);
            }
        }
        long hourIndex = Math.floorDiv(dayTime(), 1000L);
        if (sc.daylight() && hourIndex == s.hourIndex) return; // nobody's sitting hour can have come round
        Sittings.Clock clock = new Sittings.Clock(hourIndex, now, sc.daylight(), set.fallbackTicks(), set.dayStart(), set.midMealHours());
        List<Villager> due = Sittings.due(s, clock, s.villagers, ACCESS, probe, s.id);
        if (due.isEmpty()) return;
        Trace.Sitting t = Sittings.sit(s, new Sittings.Rules(now, set.hunger(), set.mealPoints(), set.mealHistory()), due, ACCESS,
                new Pantry(s), probe, s.id);
        s.wantedToday += Sittings.wanted(t);
        s.givenToday += Sittings.given(t);
    }

    private void closeColony(Colony c, long cday) {
        boolean first = c.day < 0;
        long closing = c.day;
        LabourModule.close(c, cday, set.dailyWeight(), probe, now, c.id);
        if (!first && out != null) out.colony(new Rows.Colony(index, closing - c.startDay, c.id, c.researchToday, c.pool));
        c.researchToday = 0;
    }

    private void closeDay(Settlement s, boolean payday) {
        MarketModule.closeDemand(s.demand, s.today, set.dailyWeight(), probe, now, s.id, s.day);
        if (payday) {
            long label = s.day - s.startDay;
            if (out != null) s.samples.forEach((item, a) -> out.market(new Rows.Market(index, label, s.name, item, a[0] / a[7],
                    a[1] / a[7], a[3] > 0 ? a[2] / a[3] : Double.NaN, a[4] / a[7], a[5] / a[7], a[6] / a[7])));
            s.samples.clear();
            Trace.Payday pd = PayModule.payday(new Paying(s), payRules(), now, s.id, probe);
            if (out != null) {
                Map<String, Trace.Pay> pays = new HashMap<>();
                for (Trace.Pay p : pd.pays()) pays.put(p.villager(), p);
                for (Villager v : s.villagers) {
                    Trace.Pay p = pays.get(v.id);
                    out.villager(new Rows.Villager(index, label, s.name, v.id, v.name, v.hunger, Loyalty.foodFactor(v.meals),
                            p == null ? Double.NaN : p.ratio(), Market.payFactor(v.pay), loyalty(v), v.productivity, v.fatigue, v.strain,
                            v.valueMade, p == null ? Double.NaN : p.perDay(), p == null ? Double.NaN : p.going(),
                            p == null ? Double.NaN : p.mealsPaid(), p == null ? Double.NaN : p.basketValue()));
                }
                int plots = 0, untended = 0, ripe = 0;
                for (Farm f : s.farms.values()) {
                    plots += f.plots.size();
                    untended += f.untended;
                    for (Plot p : f.plots) if (ripe(p)) ripe++;
                }
                out.settlement(new Rows.Settlement(index, label, s.name, s.villagers.size(), s.wantedToday, s.givenToday,
                        servingsInStore(s), s.harvestsToday, plots, untended, ripe, pd.mealValue().value()));
            }
            s.wantedToday = 0;
            s.givenToday = 0;
            s.harvestsToday = 0;
        }
        s.today.clear();
        s.mealValue = 0;
        s.mealMeals = 0;
    }

    private PayModule.Rules payRules() {
        return new PayModule.Rules(set.hunger(), set.wageShare(), set.unwantedFactor(), set.payCap(), set.payHistory());
    }

    /** Hourly: stock averages roll on, and each item's market is sampled for the day's means. */
    private void sampleHour(Settlement s) {
        List<Trace.AvgRow> avgRows = probe.enabled() ? new ArrayList<>() : null;
        MarketModule.averageStock(s.stockAvg, s.store.stock, s.demand, avgRows);
        Set<String> items = new LinkedHashSet<>(s.stockAvg.keySet());
        s.store.stock.forEach((k, n) -> {
            if (n > 0) items.add(k);
        });
        items.addAll(s.demand.keySet());
        items.addAll(s.today.keySet());
        List<Trace.SampleRow> rows = probe.enabled() ? new ArrayList<>() : null;
        for (String item : items) {
            double have = s.store.count(item), perDay = s.demandPerDay(item), labour = labour(s.colony, item);
            double average = MarketModule.smoothedStock(s.stockAvg, s.store.stock, item);
            double scarcity = MarketModule.scarcity(item, average, perDay, set.market());
            double[] a = s.samples.computeIfAbsent(item, k -> new double[8]);
            a[0] += have;
            a[1] += perDay;
            if (perDay > 0) {
                a[2] += Market.cover(have, perDay);
                a[3]++;
            }
            a[4] += labour;
            a[5] += scarcity;
            a[6] += labour * scarcity;
            a[7]++;
            if (rows != null) rows.add(new Trace.SampleRow(item, have, average, perDay, labour, scarcity));
        }
        if (rows != null) {
            rows.sort(Comparator.comparing(Trace.SampleRow::item));
            probe.emit(new Trace.StockHour(now, s.id, s.lastHour, MarketModule.STOCK_WEIGHT, avgRows, rows));
        }
    }

    private double labour(Colony c, String item) {
        return LabourValue.of(c.labour, c.cache, book, item);
    }

    private double value(Settlement s, String item) {
        double scarcity = MarketModule.scarcity(item, MarketModule.smoothedStock(s.stockAvg, s.store.stock, item), s.demandPerDay(item),
                set.market());
        return labour(s.colony, item) * scarcity;
    }

    private double points(String item) {
        Scenario.Item i = sc.items().get(item);
        return i == null ? 0 : i.points();
    }

    private double portion(Settlement s, String item) {
        double pts = points(item);
        if (pts <= 0) return 0;
        Double p = s.portions.get(item);
        return p != null && p > 0 ? p : set.mealPoints() / pts;
    }

    private double servingsInStore(Settlement s) {
        double total = s.carryServings < 0 ? s.carryPoints / set.mealPoints() : s.carryServings;
        for (Map.Entry<String, Long> e : s.store.stock.entrySet()) {
            if (e.getValue() <= 0) continue;
            double portion = portion(s, e.getKey());
            if (portion > 0) total += e.getValue() / portion;
        }
        return total;
    }

    /** Items' recipes, edibility and base values, from the scenario. */
    private final class Book implements LabourValue.Book {
        public List<LabourValue.Recipe> recipes(String item) {
            Scenario.Item i = sc.items().get(item);
            return i == null || i.recipes() == null ? List.of() : i.recipes();
        }

        public boolean edible(String item) {
            Scenario.Item i = sc.items().get(item);
            return i != null && i.edible();
        }

        public double base(String item) {
            Scenario.Item i = sc.items().get(item);
            return i == null ? set.baseItemHours() : i.base();
        }
    }

    // ---- the modules' view of the run ----

    private static final VillagerAccess<Villager> ACCESS = new VillagerAccess<>() {
        public String id(Villager v) {
            return v.id;
        }

        public long arrived(Villager v) {
            return v.arrived;
        }

        public HungerState hunger(Villager v) {
            return v;
        }

        public int workMask(Villager v) {
            return v.workMask;
        }

        public double[] meals(Villager v) {
            return v.meals;
        }

        public void setMeals(Villager v, double[] meals) {
            v.meals = meals;
        }
    };

    /** The stockpiles as a sitting's food: one lot per food on hand, in stock order. */
    private final class Pantry implements FoodStore {
        private final Settlement s;
        private final List<String> lots = new ArrayList<>();

        Pantry(Settlement s) {
            this.s = s;
        }

        public List<Trace.Food> lots() {
            List<Trace.Food> foods = new ArrayList<>();
            for (Map.Entry<String, Long> e : s.store.stock.entrySet()) {
                double pts = points(e.getKey());
                if (e.getValue() <= 0 || pts <= 0) continue;
                lots.add(e.getKey());
                foods.add(new Trace.Food(0, e.getKey(), e.getValue(), pts, portion(s, e.getKey()),
                        sc.items().get(e.getKey()).plainness()));
            }
            return foods;
        }

        public Taken take(int lot, int n) {
            String item = lots.get(lot);
            int k = s.store.take(item, n);
            if (k <= 0) return new Taken(k, Double.NaN);
            s.drew(item, k, 0, now, probe);
            double each = value(s, item);
            s.mealValue += k * each;
            s.mealMeals += k * points(item) / set.mealPoints();
            return new Taken(k, each);
        }
    }

    /** A settlement at payday. */
    private final class Paying implements Payroll<Villager> {
        private final Settlement s;

        Paying(Settlement s) {
            this.s = s;
        }

        public double drawnValue() {
            return s.mealValue;
        }

        public double drawnMeals() {
            return s.mealMeals;
        }

        public double storeMealValue() {
            return PayModule.storeMealValue(s.store.stock, Run.this::points, item -> Run.this.value(s, item), set.mealPoints(), set.baseMealHours());
        }

        public List<Villager> villagers() {
            return s.villagers;
        }

        public String id(Villager v) {
            return v.id;
        }

        public long arrived(Villager v) {
            return v.arrived;
        }

        public PayState pay(Villager v) {
            return v;
        }

        public double[] meals(Villager v) {
            return v.meals;
        }

        public String profession(Villager v) {
            return v.profession;
        }

        public double[] workHours(Villager v) {
            return new double[]{v.farmHours, v.studyHours};
        }

        public long farmWorked(Villager v) {
            return v.workedFarm;
        }

        public long studyWorked(Villager v) {
            return v.workedStudy;
        }

        public List<PayModule.Line> wages(String profession) {
            return s.wages.getOrDefault(profession, List.of());
        }

        public int take(String item, int count) {
            if (!sc.items().containsKey(item)) return -1;
            int got = s.store.take(item, count);
            s.drew(item, got, 1, now, probe);
            return got;
        }

        public double value(String item) {
            return Run.this.value(s, item);
        }

        public boolean wanted(String profession, String item) {
            return s.wants.getOrDefault(profession, List.of()).contains(item);
        }
    }

    // ---- events ----

    private void apply(Event e) {
        Settlement s = settlement(e.settlement());
        if (s == null) return;
        switch (e.kind()) {
            case "stock" -> {
                long n = Math.round(e.amount());
                if (n > 0) s.store.put(e.item(), n);
                else s.store.take(e.item(), (int) Math.min(Integer.MAX_VALUE, -n));
            }
            case "growth" -> {
                for (Farm f : s.farms.values()) {
                    if (!"*".equals(e.target()) && !f.id.equals(e.target())) continue;
                    f.growth = e.amount();
                    f.growthUntil = Event.tickOf(start, e.until());
                }
            }
            case "leave" -> {
                Villager v = s.villager(e.target());
                if (v != null) s.villagers.remove(v);
            }
            case "join" -> {
                Villager like = s.villager(e.target());
                if (like == null) return;
                Villager v = like.newcomer(new UUID(random.nextLong(), random.nextLong()), e.name() == null ? "Newcomer" : e.name(), now);
                everyone.put(v.uuid, v);
                s.villagers.add(v);
            }
            case "portion" -> s.portions.put(e.item(), e.amount());
            case "wage" -> {
                List<PayModule.Line> lines = new ArrayList<>(s.wages.getOrDefault(e.target(), List.of()));
                lines.removeIf(l -> l.item().equals(e.item()));
                if (e.amount() >= 1) lines.add(new PayModule.Line(e.item(), (int) Math.round(e.amount())));
                s.wages.put(e.target(), lines);
            }
            case "mix" -> {
                Farm f = s.farms.get(e.target());
                if (f != null) {
                    Map<String, Integer> mix = new LinkedHashMap<>(f.mix);
                    if (e.amount() > 0) mix.put(e.item(), (int) Math.round(e.amount()));
                    else mix.remove(e.item());
                    f.mix = mix;
                }
            }
            case "policy" -> {
                if ("portioning".equals(e.target())) s.portioning = e.name();
                else if ("food_order".equals(e.target())) s.foodOrder = e.name();
            }
            default -> {
            }
        }
    }

    private Settlement settlement(String key) {
        for (Colony c : colonies) {
            for (Settlement s : c.settlements) {
                if (key == null || key.isEmpty() || s.id.equals(key) || s.name.equalsIgnoreCase(key)) return s;
            }
        }
        return null;
    }

    // ---- state ----

    static final class Villager implements HungerState, ValueState, PayState {
        final UUID uuid;
        final String id, name;
        final long arrived;
        final List<String> hours;
        final int workMask;
        final double farmHours, studyHours, housing;
        final String profession;
        final boolean employed;
        double hunger, accrued;
        long updated, farmMark, studyMark, lastSitting;
        double[] meals, pay;
        double valueMade, valueToday, pointsToday;
        long workedFarm, workedStudy;
        double fatigue;
        int strain;
        long workToday, workDay;
        double productivity, loyalty;

        Villager(Scenario.Villager v) {
            this(UUID.fromString(v.id()), v.name(), v.arrived(), v.hours(), v.workMask(), v.farmHours(), v.studyHours(), v.housing(),
                    v.profession(), v.employed());
            Scenario.Appetite a = v.appetite();
            hunger = a.hunger();
            accrued = a.accrued();
            updated = a.updated();
            farmMark = a.farmMark();
            studyMark = a.studyMark();
            lastSitting = a.lastSitting();
            meals = v.meals().clone();
            pay = v.pay().clone();
            valueMade = v.valueMade();
            valueToday = v.valueToday();
            pointsToday = v.pointsToday();
            workedFarm = v.workedFarm();
            workedStudy = v.workedStudy();
            fatigue = v.work().fatigue();
            strain = v.work().strain();
            workToday = v.work().today();
            workDay = v.work().day();
            productivity = v.productivity();
        }

        private Villager(UUID uuid, String name, long arrived, List<String> hours, int workMask, double farmHours, double studyHours,
                         double housing, String profession, boolean employed) {
            this.uuid = uuid;
            this.id = uuid.toString();
            this.name = name;
            this.arrived = arrived;
            this.hours = hours;
            this.workMask = workMask;
            this.farmHours = farmHours;
            this.studyHours = studyHours;
            this.housing = housing;
            this.profession = profession;
            this.employed = employed;
        }

        /** Someone the books knew who's no longer here (value made still lands on them, as in the game). */
        static Villager departed(UUID id) {
            Villager v = new Villager(id, "", 0, null, 0, 0, 0, 0, null, false);
            v.valueMade = -1;
            v.meals = new double[0];
            v.pay = new double[0];
            return v;
        }

        /** Someone new on the same hours: hungry from now, no history, a novice. */
        Villager newcomer(UUID id, String name, long now) {
            Villager v = new Villager(id, name, now, hours, workMask, farmHours, studyHours, housing, profession, employed);
            v.updated = -1;
            v.lastSitting = -1;
            v.meals = new double[0];
            v.pay = new double[0];
            v.valueMade = -1;
            v.workDay = -1;
            v.productivity = 1;
            return v;
        }

        String place(int hour) {
            return hours == null || hours.size() != 24 ? null : hours.get(hour);
        }

        int hoursAt(String place) {
            int n = 0;
            if (hours != null) for (String h : hours) if (place.equals(h)) n++;
            return n;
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

        public double valueMade() {
            return valueMade;
        }

        public void setValueMade(double v) {
            valueMade = v;
        }

        public double valueToday() {
            return valueToday;
        }

        public void setValueToday(double v) {
            valueToday = v;
        }

        public double pointsToday() {
            return pointsToday;
        }

        public void setPointsToday(double p) {
            pointsToday = p;
        }

        public double[] pay() {
            return pay;
        }

        public void setPay(double[] p) {
            pay = p;
        }

        public void setSlip(double going, double meals, double basket) {
        }
    }

    static final class Plot {
        final int x, y, z, field;
        final long key;
        final float soil;
        final boolean lit, reachable;
        String crop;
        int age;
        double chance;

        Plot(Scenario.Plot p) {
            x = p.x();
            y = p.y();
            z = p.z();
            field = p.field();
            key = Growth.key(x, y, z);
            soil = p.soil();
            lit = p.lit();
            reachable = p.reachable();
            crop = p.crop() == null ? "" : p.crop();
            age = p.age();
        }
    }

    static final class Farm {
        final String id;
        final long pos;
        final List<Plot> plots = new ArrayList<>();
        final Map<Long, Plot> byKey = new HashMap<>();
        Map<String, Integer> mix;
        double growth = 1;
        long growthUntil = Long.MIN_VALUE;
        int untended;

        Farm(Scenario.Farm f) {
            id = f.id();
            pos = Long.parseLong(f.id());
            mix = new LinkedHashMap<>(f.mix());
            for (Scenario.Plot p : f.plots()) {
                Plot plot = new Plot(p);
                plots.add(plot);
                byKey.put(plot.key, plot);
            }
        }

        /** Plots growing each crop. */
        Map<String, Integer> counts() {
            Map<String, Integer> out = new HashMap<>();
            for (Plot p : plots) if (!p.crop.isEmpty()) out.merge(p.crop, 1, Integer::sum);
            return out;
        }

        /** The mix; a farm without one gets 100% of whatever grows most on it, or wheat. */
        Map<String, Integer> mix() {
            if (mix.isEmpty()) {
                String most = counts().entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(DEFAULT_SEED);
                mix = new LinkedHashMap<>(Map.of(most, 100));
            }
            return mix;
        }
    }

    static final class FarmDay implements FarmLog {
        double ticks;
        final Map<UUID, Double> weight = new HashMap<>();
        final Map<String, double[]> crops = new LinkedHashMap<>();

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

    /** The stockpiles: counts by item, and room when it's known (spare in each item's containers, then free containers). */
    static final class Store {
        final Map<String, Long> stock;
        final Map<String, Long> spare;
        final List<Map<String, Long>> free;
        final boolean limited;

        Store(Scenario.Store s) {
            stock = new LinkedHashMap<>(s.stock());
            limited = s.spare() != null && s.free() != null;
            spare = limited ? new HashMap<>(s.spare()) : null;
            free = limited ? new ArrayList<>(s.free()) : null;
        }

        long count(String item) {
            return stock.getOrDefault(item, 0L);
        }

        /** Whether all of these would fit (each item's spare room, then free containers, each claimed by one item). */
        boolean fits(List<Scenario.Drop> drops) {
            if (!limited) return true;
            Map<String, Long> need = new LinkedHashMap<>();
            for (Scenario.Drop d : drops) if (d.count() > 0) need.merge(d.item(), (long) d.count(), Long::sum);
            Set<Integer> used = new HashSet<>();
            for (Map.Entry<String, Long> e : need.entrySet()) {
                long left = e.getValue() - spare.getOrDefault(e.getKey(), 0L);
                for (int i = 0; i < free.size() && left > 0; i++) {
                    if (used.add(i)) left -= free.get(i).getOrDefault(e.getKey(), 0L);
                }
                if (left > 0) return false;
            }
            return true;
        }

        /** Stores items, claiming free containers as their own fill up. */
        void add(String item, long n) {
            stock.merge(item, n, Long::sum);
            if (!limited) return;
            long room = spare.getOrDefault(item, 0L);
            while (room < n && !free.isEmpty()) {
                long cap = free.get(0).getOrDefault(item, 0L);
                free.remove(0);
                room += cap;
            }
            spare.put(item, Math.max(0, room - n));
        }

        /** Puts items in by hand (room isn't checked). */
        void put(String item, long n) {
            stock.merge(item, n, Long::sum);
            if (limited) spare.put(item, Math.max(0, spare.getOrDefault(item, 0L) - n));
        }

        int take(String item, int n) {
            long have = count(item);
            int got = (int) Math.max(0, Math.min(have, n));
            if (got > 0) {
                stock.put(item, have - got);
                if (limited) spare.merge(item, (long) got, Long::sum);
            }
            return got;
        }
    }

    final class Settlement implements SettlementMeals {
        final String id, name;
        final Colony colony;
        final long offset, startDay;
        long day, hourIndex, lastHour;
        double carryServings, carryPoints;
        String portioning, foodOrder;
        final Map<String, Double> portions, stockAvg;
        final Map<String, double[]> demand, today;
        double mealValue, mealMeals;
        final Store store;
        final Map<String, List<PayModule.Line>> wages;
        final Map<String, List<String>> wants;
        final List<Villager> villagers = new ArrayList<>();
        final Map<String, Farm> farms = new LinkedHashMap<>();
        final Set<String> desks;
        final Map<Long, Plot> plots = new HashMap<>();
        /** Today's hourly market samples per item: stock, demand, cover (sum, count), labour, scarcity, value, samples. */
        final Map<String, double[]> samples = new LinkedHashMap<>();
        double wantedToday, givenToday;
        int harvestsToday;

        Settlement(Scenario.Settlement s, Colony colony) {
            id = s.id();
            name = s.name();
            this.colony = colony;
            offset = 100 + Math.floorMod(UUID.fromString(s.id()).hashCode(), 200);
            day = s.day();
            startDay = s.day();
            hourIndex = s.hourIndex();
            lastHour = s.lastHour();
            carryServings = s.carryServings();
            carryPoints = s.carryPoints();
            portioning = s.portioning();
            foodOrder = s.foodOrder();
            portions = new HashMap<>(s.portions());
            stockAvg = new HashMap<>(s.stockAvg());
            demand = copy(s.demand());
            today = copy(s.today());
            mealValue = s.mealValue();
            mealMeals = s.mealMeals();
            store = new Store(s.store());
            wages = new HashMap<>();
            s.wages().forEach((k, v) -> wages.put(k, new ArrayList<>(v)));
            wants = s.wants();
            for (Scenario.Villager v : s.villagers()) {
                Villager r = new Villager(v);
                villagers.add(r);
                everyone.put(r.uuid, r);
            }
            for (Scenario.Farm f : s.farms()) {
                Farm farm = new Farm(f);
                farms.put(farm.id, farm);
                for (Plot p : farm.plots) plots.put(p.key, p);
            }
            desks = new HashSet<>(s.desks());
            for (Plot p : plots.values()) speed(p);
        }

        Villager villager(String key) {
            for (Villager v : villagers) if (v.id.equals(key) || v.name.equalsIgnoreCase(key)) return v;
            return null;
        }

        /** A crop changed on a plot: it and the plots around it grow at a new speed. */
        void cropChanged(Plot p) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    Plot n = plots.get(Growth.key(p.x + dx, p.y, p.z + dz));
                    if (n != null) speed(n);
                }
            }
        }

        private void speed(Plot p) {
            Scenario.Crop crop = sc.crops().get(p.crop);
            if (crop == null) {
                p.chance = 0;
                return;
            }
            boolean ew = same(p, -1, 0) || same(p, 1, 0), ns = same(p, 0, -1) || same(p, 0, 1);
            boolean diagonal = same(p, -1, -1) || same(p, 1, -1) || same(p, 1, 1) || same(p, -1, 1);
            p.chance = Growth.chance(Growth.speed(p.soil, ew, ns, diagonal), crop.tickShare());
        }

        private boolean same(Plot p, int dx, int dz) {
            Plot n = plots.get(Growth.key(p.x + dx, p.y, p.z + dz));
            return n != null && !n.crop.isEmpty() && n.crop.equals(p.crop);
        }

        double demandPerDay(String item) {
            double[] d = demand.get(item);
            if (d == null) d = today.get(item);
            return d == null ? 0 : d[0] + d[1] + d[2];
        }

        /** Something was taken from the stockpiles: kind 0 meal, 1 wage, 2 other use. */
        void drew(String item, int count, int kind, long now, Probe probe) {
            if (count <= 0) return;
            today.computeIfAbsent(item, k -> new double[3])[kind] += count;
            if (probe.enabled()) probe.emit(new Trace.Drew(now, id, item, count, kind));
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

    final class Colony implements ColonyLabour {
        final String id;
        final long offset, startDay;
        long day;
        final Map<String, double[]> labour, today;
        final Map<Long, FarmDay> farms = new HashMap<>();
        final Map<String, Double> cache = new HashMap<>();
        final List<Settlement> settlements = new ArrayList<>();
        double pool, researchToday;

        Colony(Scenario.Colony c) {
            id = c.id();
            offset = Math.floorMod(UUID.fromString(c.id()).hashCode(), 100);
            day = c.day();
            startDay = c.day();
            labour = copy(c.labour());
            today = copy(c.today());
            pool = c.researchPool();
            c.farms().forEach((pos, f) -> {
                FarmDay fd = new FarmDay();
                fd.ticks = f.ticks();
                f.weight().forEach((v, w) -> fd.weight.put(UUID.fromString(v), w));
                f.crops().forEach((item, cr) -> fd.crops.put(item, cr.clone()));
                farms.put(Long.parseLong(pos), fd);
            });
            for (Scenario.Settlement s : c.settlements()) settlements.add(new Settlement(s, this));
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

        public Map<Long, FarmDay> farms() {
            return farms;
        }

        public boolean crop(String item) {
            return main.containsValue(item);
        }

        public Map<String, Double> mixShares(long farm) {
            for (Settlement s : settlements) {
                for (Farm f : s.farms.values()) {
                    if (f.pos != farm || f.mix.isEmpty()) continue;
                    return LabourModule.mixShares(f.mix, seed -> main.getOrDefault(seed, seed));
                }
            }
            return Map.of();
        }

        public double labourOf(String item) {
            return Run.this.labour(this, item);
        }

        public void labourChanged() {
            cache.clear();
        }

        public List<UUID> villagers() {
            List<UUID> out = new ArrayList<>();
            for (Settlement s : settlements) for (Villager v : s.villagers) out.add(v.uuid);
            return out;
        }

        public ValueState value(UUID villager) {
            return everyone.computeIfAbsent(villager, Villager::departed);
        }
    }

    private static Map<String, double[]> copy(Map<String, double[]> m) {
        Map<String, double[]> out = new HashMap<>();
        m.forEach((k, v) -> out.put(k, v.clone()));
        return out;
    }
}
