package dev.concord.sim.econ;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LarderTest {
    private static final List<Larder.Food> FOODS = List.of(new Larder.Food("bread", 2, 1), new Larder.Food("carrot", 6, 0.5));

    @Test
    void whatTheresMostOfGoesFirst() {
        assertEquals(5, Larder.meals(FOODS), 1e-12);
        assertEquals(Map.of("carrot", 2), Larder.eat(FOODS, 1));
        assertEquals(Map.of("carrot", 2, "bread", 1), Larder.eat(FOODS, 1.5)); // evened out by then
    }

    @Test
    void theyEatAllThereIsAndNoMore() {
        assertEquals(Map.of("bread", 2, "carrot", 6), Larder.eat(FOODS, 9));
        assertEquals(Map.of(), Larder.eat(FOODS, 0));
        assertEquals(Map.of(), Larder.eat(List.of(), 2));
    }
}
