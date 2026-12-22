package dev.concord.sim.econ;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Payday edges the golden traces never reached. */
class PayModuleTest {
    private static final PayModule.Rules RULES = new PayModule.Rules(Samples.HUNGER, 0.3, 0.5, 1.25, 3);

    /** A worker: when they arrived, their profession, value made, and what payday left them. */
    static final class Worker implements PayState {
        final String id, profession;
        final long arrived;
        final double valueMade;
        double[] pay = new double[0];
        double going, meals, basket;

        Worker(String id, long arrived, String profession, double valueMade) {
            this.id = id;
            this.arrived = arrived;
            this.profession = profession;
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
            this.going = going;
            this.meals = meals;
            this.basket = basket;
        }
    }

    /** A settlement with a stock of items (anything not in it doesn't exist) at fixed values. */
    static class Staff implements Payroll<Worker> {
        final List<Worker> workers = new ArrayList<>();
        final Map<String, List<PayModule.Line>> wages = new HashMap<>();
        final Map<String, Integer> stock = new LinkedHashMap<>();
        final Map<String, Double> values = new HashMap<>();
        final Map<String, String> wanted = new HashMap<>();

        public double drawnValue() {
            return 1;
        }

        public double drawnMeals() {
            return 1;
        }

        public double storeMealValue() {
            return 1;
        }

        public List<Worker> villagers() {
            return workers;
        }

        public String id(Worker w) {
            return w.id;
        }

        public long arrived(Worker w) {
            return w.arrived;
        }

        public PayState pay(Worker w) {
            return w;
        }

        public double[] meals(Worker w) {
            return new double[]{1};
        }

        public String profession(Worker w) {
            return w.profession;
        }

        public double[] workHours(Worker w) {
            return new double[]{8, 0};
        }

        public long farmWorked(Worker w) {
            return 0;
        }

        public long studyWorked(Worker w) {
            return 0;
        }

        public List<PayModule.Line> wages(String profession) {
            return wages.getOrDefault(profession, List.of());
        }

        public int take(String item, int count) {
            Integer have = stock.get(item);
            if (have == null) return -1;
            int got = Math.min(have, count);
            stock.put(item, have - got);
            return got;
        }

        public double value(String item) {
            return values.getOrDefault(item, 0.0);
        }

        public boolean wanted(String profession, String item) {
            return item.equals(wanted.get(profession));
        }
    }

    @Test
    void aMealIsValuedFromTheStoreWhenLittleWasDrawn() {
        assertEquals(7, PayModule.mealValue(1, 0.05, () -> 7), 0);
        assertEquals(16, PayModule.mealValue(1, 0.0625, () -> 7), 0);
    }

    @Test
    void theStoreCountsOnlyFoodOnHand() {
        Map<String, Long> stock = new LinkedHashMap<>();
        stock.put("bread", 3L);
        stock.put("stone", 5L);
        stock.put("apple", 0L);
        Map<String, Double> points = Map.of("bread", 5.0, "stone", 0.0, "apple", 4.0);
        List<String> valued = new ArrayList<>();
        double v = PayModule.storeMealValue(stock, points::get, item -> {
            valued.add(item);
            return 2;
        }, 5, 0.5);
        assertEquals(2, v, 0);
        assertEquals(List.of("bread"), valued); // nothing looked up for what isn't food on hand
        assertEquals(0.5, PayModule.storeMealValue(Map.of("stone", 5L), points::get, item -> 2, 5, 0.5), 0);
    }

    @Test
    void beingFedCountsForAtMostAFifthOver() {
        PayModule.Owed o = PayModule.owed(1, 2, 0, new double[]{1.5, 1.5}, RULES);
        assertEquals(2.4, o.meals(), 1e-12);
    }

    @Test
    void mealsTheyBoughtThemselvesAreNoPay() {
        assertEquals(1, PayModule.owed(1, 2, 0, new double[]{1}, 0.5, RULES).meals(), 1e-12);
        assertEquals(2, PayModule.owed(1, 2, 0, new double[]{1}, 0.5, RULES).going(), 1e-12);
    }

    @Test
    void aShopkeeperIsReckonedToMakeWhatTheOthersDoOnAverage() {
        Staff s = new Staff();
        s.workers.add(new Worker("a", 1, "farmer", 30));
        s.workers.add(new Worker("b", 2, "scholar", 10));
        s.workers.add(new Worker("idle", 3, null, 0));
        s.workers.add(new Worker("new", 4, "farmer", -1)); // no day's work closed yet
        s.workers.add(new Worker("shop", 5, "shopkeeper", 0));
        Trace.Payday pd = PayModule.payday(s, RULES, 0, "s", Probe.NONE);
        assertEquals(20, pd.pays().get(4).valueMade(), 1e-12);
        assertEquals(30, pd.pays().get(0).valueMade(), 1e-12);
    }

    @Test
    void theLongestServingArePaidFirst() {
        Staff s = new Staff();
        Worker late = new Worker("late", 200, "farmer", 0), early = new Worker("early", 100, "farmer", 0);
        s.workers.add(late);
        s.workers.add(early);
        s.wages.put("farmer", List.of(new PayModule.Line("bread", 1)));
        s.stock.put("bread", 1);
        s.values.put("bread", 2.0);
        Trace.Payday pd = PayModule.payday(s, RULES, 0, "s", Probe.NONE);
        assertEquals(List.of("early", "late"), pd.pays().stream().map(Trace.Pay::villager).toList());
        assertEquals(1, early.basket, 0);
        assertEquals(0, late.basket, 0);
    }

    @Test
    void itemsThatDontExistAreLeftOut() {
        Staff s = new Staff();
        Worker w = new Worker("w", 0, "farmer", 0);
        s.workers.add(w);
        s.wages.put("farmer", List.of(new PayModule.Line("nope", 2), new PayModule.Line("bread", 1)));
        s.stock.put("bread", 5);
        s.values.put("bread", 2.0);
        Trace.Payday pd = PayModule.payday(s, RULES, 0, "s", Probe.NONE);
        assertEquals(List.of("bread"), pd.pays().get(0).basket().stream().map(Trace.BasketLine::item).toList());
        assertEquals(1, w.basket, 0);
    }

    @Test
    void wantedItemsCountInFull() {
        Staff s = new Staff();
        Worker w = new Worker("w", 0, "farmer", 0);
        s.workers.add(w);
        s.wages.put("farmer", List.of(new PayModule.Line("bread", 1), new PayModule.Line("hoe", 1)));
        s.wanted.put("farmer", "hoe");
        s.stock.put("bread", 1);
        s.stock.put("hoe", 1);
        s.values.put("bread", 2.0);
        s.values.put("hoe", 4.0);
        PayModule.payday(s, RULES, 0, "s", Probe.NONE);
        assertEquals(1 + 4, w.basket, 0);
    }

    @Test
    void theSlipHasTheGoingWageMealsAndBasket() {
        Staff s = new Staff();
        Worker w = new Worker("w", 0, "farmer", 100); // makes enough that the going wage is a share of it
        s.workers.add(w);
        PayModule.payday(s, RULES, 0, "s", Probe.NONE);
        double perDay = 8.0 / 8 + 16.0 / 16;
        assertEquals(0.3 * 100, w.going, 1e-12);
        assertEquals(perDay, w.meals, 1e-12);
        assertEquals(0, w.basket, 0);
        assertEquals(1, w.pay.length);
        assertEquals(perDay / 30, w.pay[0], 1e-12);
    }

    @Test
    void whatsShortIsSharedByWhatEachIsOwed() {
        assertArrayEquals(new int[]{10, 30}, PayModule.share(new int[]{10, 30}, 40));
        assertArrayEquals(new int[]{5, 15}, PayModule.share(new int[]{10, 30}, 20));
        assertArrayEquals(new int[]{2, 1, 1}, PayModule.share(new int[]{9, 9, 9}, 4)); // the odd one to the first
        assertArrayEquals(new int[]{0, 0}, PayModule.share(new int[]{10, 30}, 0));
        assertArrayEquals(new int[]{0, 1}, PayModule.share(new int[]{0, 5}, 1));
    }

    @Test
    void coinTopsMealsUpToTheGoingWageButNeverPastADaysWork() {
        assertEquals(20, PayModule.coins(new PayModule.Owed(2, 3, 3, 1), 0.1, 50, 8, 999));
        assertEquals(0, PayModule.coins(new PayModule.Owed(2, 3, 3, 3.6), 0.1, 30, 8, 999)); // well fed, and a day's wage put by: nothing's missing
        assertEquals(30, PayModule.coins(new PayModule.Owed(2, 3, 3, 3.6), 0.1, 0, 8, 999)); // fed for nothing with an empty purse: enough to start buying
        assertEquals(80, PayModule.coins(new PayModule.Owed(2, 23, 23, 0), 0.1, 0, 8, 999)); // a famine
        assertEquals(0, PayModule.coins(new PayModule.Owed(2, 3, 3, 1), 0, 0, 8, 999));
    }

    @Test
    void aShortTreasuryPaysEveryoneSome() {
        Staff s = new Staff() {
            @Override
            public boolean shared(String item) {
                return item.equals("coin");
            }

            @Override
            public long available(String item) {
                return stock.get(item);
            }
        };
        Worker early = new Worker("early", 100, "farmer", 0), late = new Worker("late", 200, "farmer", 0);
        s.workers.add(late);
        s.workers.add(early);
        s.wages.put("farmer", List.of(new PayModule.Line("coin", 10)));
        s.wanted.put("farmer", "coin");
        s.stock.put("coin", 11);
        s.values.put("coin", 1.0);
        Trace.Payday pd = PayModule.payday(s, RULES, 0, "s", Probe.NONE);
        assertEquals(6, early.basket, 0);
        assertEquals(5, late.basket, 0);
        assertEquals(10, pd.pays().get(1).basket().get(0).count()); // what was owed is still what was owed
    }
}
