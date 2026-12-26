package dev.concord.sim.econ;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Labour values through recipes, by hand. */
class LabourValueTest {
    /** Items with recipes, foods (edible at a base value) and everything else at 0.1. */
    static final class Items implements LabourValue.Book {
        final Map<String, List<LabourValue.Recipe>> recipes = new HashMap<>();
        final Map<String, Double> food = new HashMap<>();
        final Map<String, Map<String, Double>> used = new HashMap<>();
        int asked;

        public Map<String, Double> inputs(String item) {
            return used.getOrDefault(item, Map.of());
        }

        Items recipe(String item, int count, List<List<String>> ingredients) {
            recipes.computeIfAbsent(item, k -> new java.util.ArrayList<>()).add(new LabourValue.Recipe(count, ingredients));
            return this;
        }

        public List<LabourValue.Recipe> recipes(String item) {
            asked++;
            return recipes.getOrDefault(item, List.of());
        }

        public boolean edible(String item) {
            return food.containsKey(item);
        }

        public double base(String item) {
            return food.getOrDefault(item, 0.1);
        }

        final Map<String, LabourValue.Process> processes = new HashMap<>();

        public LabourValue.Process process(String item) {
            return processes.get(item);
        }

        /** The wheat chain: flour from a wheat in 0.02 h, bread from three flour and an eighth of a fuel in 0.05 h. */
        Items baking() {
            processes.put("flour", new LabourValue.Process(0.02, List.of(new LabourValue.Input(List.of("wheat"), 1))));
            processes.put("bread", new LabourValue.Process(0.05, List.of(new LabourValue.Input(List.of("flour"), 3),
                    new LabourValue.Input(List.of("coal", "charcoal"), 0.125))));
            return this;
        }
    }

    private static double of(Map<String, double[]> labour, Map<String, Double> cache, Items book, String item) {
        return LabourValue.of(labour, cache, book, item);
    }

    @Test
    void workIsHoursOverUnits() {
        assertEquals(0.25, of(Map.of("wheat", new double[]{1, 4}), new HashMap<>(), new Items(), "wheat"), 0);
    }

    @Test
    void tooLittleWorkFallsBackToTheBase() {
        assertEquals(0.1, of(Map.of("wheat", new double[]{0, 5}), new HashMap<>(), new Items(), "wheat"), 0);
        assertEquals(0.1, of(Map.of("wheat", new double[]{1, 5e-4}), new HashMap<>(), new Items(), "wheat"), 0);
    }

    @Test
    void researchIsFreeWithoutDeskHours() {
        assertEquals(0, of(Map.of(), new HashMap<>(), new Items(), LabourModule.RESEARCH), 0);
    }

    @Test
    void theCheapestRecipeAndOptionWin() {
        Items book = new Items()
                .recipe("bread", 1, List.of(List.of("wheat"), List.of("wheat"), List.of("wheat")))
                .recipe("bread", 2, List.of(List.of("rye", "wheat")));
        Map<String, double[]> labour = Map.of("wheat", new double[]{1, 4}, "rye", new double[]{1, 2});
        assertEquals(0.25 / 2, of(labour, new HashMap<>(), book, "bread"), 0);
    }

    @Test
    void cookedFoodIsWorthAtLeastItsBaseUnlessWorkIsBehindIt() {
        Items book = new Items().recipe("stew", 1, List.of(List.of("bowl")));
        book.food.put("stew", 0.6);
        assertEquals(0.6, of(Map.of(), new HashMap<>(), book, "stew"), 0); // the bowl's 0.1 is less
        Map<String, Double> cache = new HashMap<>();
        assertEquals(0.05, of(Map.of("bowl", new double[]{0.1, 2}), cache, book, "stew"), 1e-15);
        assertTrue(LabourValue.workedChain(Map.of(), cache, "stew"));
    }

    @Test
    void aRecipeMissingAnIngredientDoesntCount() {
        Items book = new Items().recipe("cake", 1, List.of(List.of("milk"), List.of()));
        book.food.put("cake", 2.0);
        assertEquals(2, of(Map.of(), new HashMap<>(), book, "cake"), 0);
    }

    @Test
    void recipesMakingNothingAreSkipped() {
        Items book = new Items().recipe("x", 0, List.of(List.of("y")));
        assertEquals(0.1, of(Map.of(), new HashMap<>(), book, "x"), 0);
    }

    @Test
    void loopsEndAtTheBaseValue() {
        Items book = new Items().recipe("a", 1, List.of(List.of("b"))).recipe("b", 1, List.of(List.of("a")));
        assertEquals(0.1, of(Map.of(), new HashMap<>(), book, "a"), 0);
    }

    @Test
    void recipesAreFollowedOnlySoDeep() {
        Items book = new Items();
        for (int i = 0; i < 8; i++) book.recipe("i" + i, 1, List.of(List.of("i" + (i + 1)), List.of("i" + (i + 1))));
        // i5 is past the depth: its base 0.1; each step up doubles it
        assertEquals(0.1 * 32, of(Map.of(), new HashMap<>(), book, "i0"), 1e-12);
    }

    @Test
    void valuesAreCachedUntilLabourMoves() {
        Items book = new Items().recipe("bread", 1, List.of(List.of("wheat")));
        Map<String, Double> cache = new HashMap<>();
        Map<String, double[]> labour = new HashMap<>(Map.of("wheat", new double[]{1, 4}));
        of(labour, cache, book, "bread");
        int asked = book.asked;
        labour.put("wheat", new double[]{1, 1});
        assertEquals(0.25, of(labour, cache, book, "bread"), 0);
        assertEquals(asked, book.asked);
        assertFalse(cache.isEmpty());
    }

    @Test
    void aProcessedGoodIsItsInputsPlusTheStandardWork() {
        Items book = new Items().baking();
        Map<String, double[]> labour = Map.of("wheat", new double[]{1, 4}); // 0.25 h a wheat
        Map<String, Double> cache = new HashMap<>();
        assertEquals(0.27, of(labour, cache, book, "flour"), 1e-9);
        // three flour, an eighth of the cheaper fuel (both at the 0.1 base), and the baking
        assertEquals(3 * 0.27 + 0.125 * 0.1 + 0.05, of(labour, cache, book, "bread"), 1e-9);
        assertTrue(LabourValue.workedChain(labour, cache, "bread"));
    }

    @Test
    void measuredWorkReplacesTheStandardHours() {
        Items book = new Items().baking();
        Map<String, double[]> labour = new HashMap<>();
        labour.put("wheat", new double[]{1, 4});
        labour.put("flour", new double[]{2, 20}); // 0.1 h of bakers' time a flour
        assertEquals(0.35, of(labour, new HashMap<>(), book, "flour"), 1e-9);
        assertEquals(0.1, LabourValue.added(labour, new HashMap<>(), book, "flour"), 1e-9);
        // unworked: the standard hours; and anything unprocessed adds its whole value
        assertEquals(0.05, LabourValue.added(labour, new HashMap<>(), book, "bread"), 1e-9);
        assertEquals(0.25, LabourValue.added(labour, new HashMap<>(), book, "wheat"), 1e-9);
    }

    @Test
    void aProcessBeatsARecipeAndTheCheaperFuelCounts() {
        Items book = new Items().baking().recipe("bread", 1, List.of(List.of("wheat"), List.of("wheat"), List.of("wheat")));
        book.food.put("bread", 0.5);
        Map<String, double[]> labour = new HashMap<>();
        labour.put("wheat", new double[]{1, 100}); // cheap wheat: the recipe would say 0.03, the base 0.5
        labour.put("charcoal", new double[]{4, 100}); // 0.04, under coal's 0.1 base
        assertEquals(3 * (0.01 + 0.02) + 0.125 * 0.04 + 0.05, of(labour, new HashMap<>(), book, "bread"), 1e-9);
    }

    @Test
    void aProcessThatLoopsCountsTheInputAtItsBase() {
        Items book = new Items();
        book.processes.put("a", new LabourValue.Process(0.5, List.of(new LabourValue.Input(List.of("a"), 2))));
        assertEquals(0.5 + 2 * 0.1, of(Map.of(), new HashMap<>(), book, "a"), 1e-9);
    }

    @Test
    void whatWasUsedOnItIsPartOfItsValueThroughEveryStep() {
        Items book = new Items();
        book.used.put("beef", Map.of("wheat", 4.0));
        book.used.put("steak", Map.of("beef", 1.0, "charcoal", 0.1));
        Map<String, double[]> labour = new HashMap<>();
        labour.put("wheat", new double[]{1, 10}); // 0.1
        labour.put("beef", new double[]{2, 10}); // 0.2 of the herder's, and 0.4 of feed
        labour.put("steak", new double[]{1, 20}); // 0.05 of the cook's
        Map<String, Double> cache = new HashMap<>();
        assertEquals(0.6, of(labour, cache, book, "beef"), 1e-9);
        assertEquals(0.6 + 0.01 + 0.05, of(labour, cache, book, "steak"), 1e-9);
        assertTrue(LabourValue.workedChain(labour, cache, "steak"));
        // Its makers are credited with their own work alone.
        assertEquals(0.05, LabourValue.added(labour, cache, book, "steak"), 1e-9);
    }

    @Test
    void aMachinesGoodIsWorthWhatWentIntoItWithNoHoursOfItsOwn() {
        Items book = new Items();
        book.used.put("billet", Map.of("ingot", 1.0));
        Map<String, double[]> labour = Map.of("ingot", new double[]{3, 10}, "billet", new double[]{0, 5});
        assertEquals(0.3, of(labour, new HashMap<>(), book, "billet"), 1e-9);
        assertEquals(0, LabourValue.added(labour, new HashMap<>(), book, "billet"), 1e-9);
    }

    @Test
    void whatsMadeFromItselfEndsAtTheBaseValue() {
        Items book = new Items();
        book.used.put("a", Map.of("b", 1.0));
        book.used.put("b", Map.of("a", 1.0));
        Map<String, double[]> labour = Map.of("a", new double[]{1, 10}, "b", new double[]{1, 10});
        assertEquals(0.1 + 0.1 + 0.1, of(labour, new HashMap<>(), book, "a"), 1e-9);
    }
}
