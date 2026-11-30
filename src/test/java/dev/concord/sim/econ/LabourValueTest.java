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
        int asked;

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
}
