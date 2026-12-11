package dev.concord.sim.econ;

import dev.concord.sim.Hunger;
import dev.concord.sim.Loyalty;
import dev.concord.sim.Portioning;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Sittings: who's due to eat, and a sitting itself. A villager is due when the clock passes one of
 * their sitting hours (on waking, midday on long days, after work); with the clock stopped, every
 * so many ticks instead. At a sitting each due villager is served the hunger they've built since
 * the last one (to the half serving), food is drawn in the food order at the Granary's portions,
 * servings are split by the portioning policy, and what's left carries over.
 */
public final class Sittings {
    /** Most servings a sitting serves and what a food counts as are in Hunger.Params; this is the evening sitting for villagers without work. */
    public static final int EVENING = 18;

    private Sittings() {
    }

    public record Clock(long hourIndex, long now, boolean daylight, int every, int dayStart, int midMealHours) {
    }

    /**
     * Who eats now. hourIndex is the clock's hour index now (day time / 1000). Moves the settlement's
     * clock on, and starts the still-clock timer for villagers who haven't got one.
     */
    public static <V> List<V> due(SettlementMeals settlement, Clock clock, List<V> villagers, VillagerAccess<V> a,
                                  Probe probe, String settlementId) {
        List<V> out = new ArrayList<>();
        long idx = clock.hourIndex(), now = clock.now();
        long before = settlement.hourIndex();
        Map<V, Long> lastSat = null;
        if (probe.enabled()) {
            lastSat = new HashMap<>();
            for (V v : villagers) lastSat.put(v, a.hunger(v).lastSitting());
        }
        if (before == Long.MIN_VALUE || idx < before) {
            settlement.setHourIndex(idx);
        } else if (idx > before) {
            Set<Integer> hours = new HashSet<>();
            for (long i = Math.max(before + 1, idx - 23); i <= idx; i++) hours.add((int) Math.floorMod(i + 6, 24L));
            settlement.setHourIndex(idx);
            for (V v : villagers) {
                for (int h : slots(a.workMask(v), a.meal(v), clock)) {
                    if (hours.contains(h)) {
                        out.add(v);
                        break;
                    }
                }
            }
        }
        if (!clock.daylight()) {
            Set<V> already = new HashSet<>(out);
            for (V v : villagers) {
                HungerState h = a.hunger(v);
                if (h.lastSitting() < 0 || h.lastSitting() > now) {
                    h.setLastSitting(now);
                } else if (now - h.lastSitting() >= clock.every() && already.add(v)) {
                    out.add(v);
                }
            }
        }
        if (probe.enabled() && (idx != before || !out.isEmpty())) {
            List<Trace.Candidate> cands = new ArrayList<>();
            for (V v : villagers) {
                int mask = a.workMask(v);
                cands.add(new Trace.Candidate(a.id(v), mask, slots(mask, a.meal(v), clock), lastSat.get(v), out.contains(v), a.meal(v)));
            }
            probe.emit(new Trace.Due(now, settlementId, before, settlement.hourIndex(), clock.daylight(), clock.every(), cands));
        }
        return out;
    }

    /** Clock hours of someone's sittings, from the hours they work. */
    public static List<Integer> slots(int workMask, Clock clock) {
        return slots(workMask, -1, clock);
    }

    /** Clock hours of someone's sittings, from the hours they work and their meal hour (-1: the old midday rule). */
    public static List<Integer> slots(int workMask, int meal, Clock clock) {
        return Hunger.slots(workMask, meal, clock.dayStart(), EVENING, clock.midMealHours());
    }

    /** What a sitting needs beyond the villagers and the food: the time, hunger rules, a standard meal's points, sittings remembered. */
    public record Rules(long now, Hunger.Params hunger, double mealPoints, int mealHistory) {
    }

    /**
     * A sitting for the villagers due. Updates their hunger, last sitting and meal history, draws
     * from the store, and leaves the carry-over. Returns what happened (emitted too, if the probe's on).
     */
    public static <V> Trace.Sitting sit(SettlementMeals settlement, Rules rules, List<V> due, VillagerAccess<V> a,
                                        FoodStore store, Probe probe, String settlementId) {
        Hunger.Params p = rules.hunger();
        long now = rules.now();
        List<double[]> before = new ArrayList<>(); // accrued, want, accrued after, hunger
        List<V> eaters = new ArrayList<>();
        List<Double> wantList = new ArrayList<>();
        for (V v : due) {
            HungerState h = a.hunger(v);
            h.setLastSitting(now);
            double accrued0 = h.accrued();
            double w = Hunger.servings(accrued0, p);
            before.add(new double[]{accrued0, w, w <= 0 ? accrued0 : Math.max(-0.5, accrued0 - w), h.hunger()});
            if (w <= 0) continue;
            h.setAccrued(Math.max(-0.5, accrued0 - w));
            eaters.add(v);
            wantList.add(w);
        }
        if (eaters.isEmpty()) {
            Trace.Sitting t = new Trace.Sitting(now, settlementId, settlement.portioning(), settlement.foodOrder(),
                    settlement.carryServings(), settlement.carryServings(), settlement.carryPoints(),
                    diners(due, before, List.of(), null, null, null, null, now, a), List.of(), List.of(), 0, 0, 0, 0);
            if (probe.enabled()) probe.emit(t);
            return t;
        }
        double[] wants = new double[eaters.size()];
        double total = 0;
        for (int i = 0; i < wants.length; i++) {
            wants[i] = wantList.get(i);
            total += wants[i];
        }

        double carryRaw = settlement.carryServings();
        if (settlement.carryServings() < 0) settlement.setCarryServings(settlement.carryPoints() / rules.mealPoints());
        double servings = settlement.carryServings(), points = settlement.carryPoints();
        double carried = servings, carryPoints = points;

        List<Trace.Food> lots = store.lots();
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < lots.size(); i++) order.add(i);
        order.sort(settlement.foodOrder().equals("filling")
                ? Comparator.comparingDouble((Integer i) -> -lots.get(i).points())
                : Comparator.comparingDouble((Integer i) -> lots.get(i).plainness()).thenComparingDouble(i -> lots.get(i).points()));

        List<Trace.Draw> draws = new ArrayList<>();
        if (settlement.foodOrder().equals("varied")) {
            // Some of every food, in proportion to how many servings of each there are, so they all
            // run down together; what that leaves short is made up in the plainest-first order below.
            double need = total - servings, have = 0;
            Map<String, Double> byItem = new LinkedHashMap<>();
            for (int i : order) {
                Trace.Food f = lots.get(i);
                double sv = f.count() / f.portion();
                byItem.merge(f.item(), sv, Double::sum);
                have += sv;
            }
            if (need > 1e-9 && have > 0) {
                Map<String, Double> left = new HashMap<>();
                for (var e : byItem.entrySet()) left.put(e.getKey(), Math.min(e.getValue(), need * e.getValue() / have));
                for (int i : order) {
                    Trace.Food f = lots.get(i);
                    double want = left.getOrDefault(f.item(), 0.0);
                    int take = (int) Math.min(f.count(), Math.floor(want * f.portion() + 1e-9));
                    if (take <= 0) continue;
                    FoodStore.Taken got = store.take(i, take);
                    int n = got.got();
                    draws.add(new Trace.Draw(f.stockpile(), f.item(), take, n, n <= 0 ? Double.NaN : got.value()));
                    if (n <= 0) continue;
                    left.put(f.item(), want - n / f.portion());
                    servings += n / f.portion();
                    points += n * f.points();
                }
            }
        }
        for (int i : order) {
            Trace.Food f = lots.get(i);
            if (servings >= total - 1e-9) break;
            int need = (int) Math.min(f.count(), Math.ceil((total - servings) * f.portion() - 1e-9));
            if (need <= 0) continue;
            FoodStore.Taken got = store.take(i, need);
            int n = got.got();
            draws.add(new Trace.Draw(f.stockpile(), f.item(), need, n, n <= 0 ? Double.NaN : got.value()));
            if (n <= 0) continue;
            servings += n / f.portion();
            points += n * f.points();
        }

        long[] tenure = new long[eaters.size()];
        double[] fed = new double[eaters.size()];
        for (int i = 0; i < eaters.size(); i++) {
            tenure[i] = now - a.arrived(eaters.get(i));
            fed[i] = Loyalty.foodFactor(a.meals(eaters.get(i)));
        }
        double[] share = Portioning.splitWants(settlement.portioning(), tenure, fed, wants, servings);
        double perServing = servings > 0 ? points / servings : 0;
        double given = 0;
        double[] mealsOut = new double[eaters.size()], scores = new double[eaters.size()];
        for (int i = 0; i < eaters.size(); i++) {
            V v = eaters.get(i);
            HungerState h = a.hunger(v);
            double meals = share[i] * perServing / rules.mealPoints();
            h.setHunger(Math.max(p.floor(), h.hunger() - meals));
            double score = Hunger.fed(meals, wants[i]);
            a.setMeals(v, Loyalty.remember(a.meals(v), score, rules.mealHistory()));
            mealsOut[i] = meals;
            scores[i] = score;
            given += share[i];
        }
        double left = Math.max(0, servings - given);
        settlement.setCarryServings(left);
        settlement.setCarryPoints(left * perServing);
        Trace.Sitting t = new Trace.Sitting(now, settlementId, settlement.portioning(), settlement.foodOrder(), carryRaw, carried,
                carryPoints, diners(due, before, eaters, share, mealsOut, scores, fed, now, a), lots, draws, servings, points,
                left, left * perServing);
        if (probe.enabled()) probe.emit(t);
        return t;
    }

    /** Everyone due, with what they wanted and (eaters) what they got. */
    private static <V> List<Trace.Diner> diners(List<V> due, List<double[]> before, List<V> eaters, double[] share, double[] meals,
                                                double[] scores, double[] fed, long now, VillagerAccess<V> a) {
        List<Trace.Diner> out = new ArrayList<>(due.size());
        int next = 0; // the eaters are those due who wanted something, in the same order: no looking each up (a thousand due was half a million compares)
        for (int i = 0; i < due.size(); i++) {
            V v = due.get(i);
            double[] b = before.get(i);
            int e = next < eaters.size() && eaters.get(next) == v ? next++ : -1;
            long tenure = now - a.arrived(v);
            if (e < 0) {
                out.add(new Trace.Diner(a.id(v), b[0], b[1], b[2], tenure, Loyalty.foodFactor(a.meals(v)), b[3], 0, 0, Double.NaN, b[3]));
            } else {
                out.add(new Trace.Diner(a.id(v), b[0], b[1], b[2], tenure, fed[e], b[3], share[e], meals[e], scores[e],
                        a.hunger(v).hunger()));
            }
        }
        return out;
    }

    /** The shortfall and whether anyone went short, for the host's messages. */
    public static boolean wentShort(Trace.Sitting t) {
        for (Trace.Diner d : t.diners()) if (d.want() > 0 && d.share() < d.want() - 1e-6) return true;
        return false;
    }

    public static double wanted(Trace.Sitting t) {
        double total = 0;
        for (Trace.Diner d : t.diners()) if (d.want() > 0) total += d.want();
        return total;
    }

    public static double given(Trace.Sitting t) {
        double total = 0;
        for (Trace.Diner d : t.diners()) total += d.share();
        return total;
    }
}
