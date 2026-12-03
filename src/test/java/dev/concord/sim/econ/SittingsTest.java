package dev.concord.sim.econ;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Sitting edges the golden traces never reached. */
class SittingsTest {
    /** One diner wanting `want` servings (accrued exactly that), against these foods; returns the draws asked for. */
    private static List<int[]> draws(double carry, double want, String order, List<Trace.Food> foods) {
        List<int[]> asked = new ArrayList<>();
        Replay.Meals meals = new Replay.Meals(0, carry, carry * 5, "fair", order);
        Replay.State st = new Replay.State(want, want, -1, 0, 0, -1);
        VillagerAccess<String> a = new VillagerAccess<>() {
            public String id(String v) {
                return v;
            }

            public long arrived(String v) {
                return 0;
            }

            public HungerState hunger(String v) {
                return st;
            }

            public int workMask(String v) {
                return 0;
            }

            public double[] meals(String v) {
                return new double[0];
            }

            public void setMeals(String v, double[] m) {
            }
        };
        FoodStore store = new FoodStore() {
            public List<Trace.Food> lots() {
                return foods;
            }

            public Taken take(int lot, int n) {
                asked.add(new int[]{lot, n});
                return new Taken(n, 0);
            }
        };
        Sittings.sit(meals, new Sittings.Rules(0, Samples.HUNGER, 5, 6), List.of("v"), a, store, Probe.NONE, "s");
        return asked;
    }

    @Test
    void drawsDontRoundUpOnFloatingPointDust() {
        // 1.5 wanted, 1.2 carried: 0.3 left, which in doubles is 0.30000000000000004; × 10 a serving is 3.0000000000000004.
        // That's 3 items, not 4.
        List<int[]> asked = draws(1.2, 1.5, "cheapest", List.of(new Trace.Food(0, "x", 100, 0.5, 10, 1)));
        assertEquals(1, asked.size());
        assertEquals(3, asked.get(0)[1]);
    }

    @Test
    void equallyPlainFoodsGoLeastNutritiousFirst() {
        List<int[]> asked = draws(0, 1, "cheapest", List.of(
                new Trace.Food(0, "rich", 100, 8, 1, 0.5),
                new Trace.Food(0, "lean", 100, 3, 1, 0.5)));
        assertEquals(1, asked.get(0)[0]);
    }

    @Test
    void mostFillingFirstIgnoresPlainness() {
        List<int[]> asked = draws(0, 1, "filling", List.of(
                new Trace.Food(0, "lean", 100, 3, 1, 0.1),
                new Trace.Food(0, "rich", 100, 8, 1, 0.9)));
        assertEquals(1, asked.get(0)[0]);
    }

    @Test
    void variedEatsEveryFoodInProportionToItsStock() {
        // 30 servings of bread to 10 of carrots: a sitting of 1.5 takes about three times the bread.
        List<int[]> asked = draws(0, 1.5, "varied", List.of(
                new Trace.Food(0, "bread", 300, 5, 10, 0.5),
                new Trace.Food(0, "carrot", 100, 3, 10, 0.3)));
        int bread = 0, carrot = 0;
        for (int[] d : asked) {
            if (d[0] == 0) bread += d[1];
            else carrot += d[1];
        }
        assertTrue(carrot > 0, "carrots eaten too");
        assertEquals(15, bread + carrot);
        assertEquals(3.0, bread / (double) carrot, 0.8);
    }
}
