package dev.concord.sim;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FareTest {
    /** Vanilla's own numbers: a carrot, bread, mushroom stew, a steak; and a raw steak. */
    @Test
    void aFoodsQualityIsItsOwn() {
        double carrot = Fare.quality(3, 3.6, false), bread = Fare.quality(5, 6, false), stew = Fare.quality(6, 7.2, false), steak = Fare.quality(8, 12.8, false);
        assertTrue(carrot < 0.1 && carrot < bread && bread < stew && stew < steak, carrot + " " + bread + " " + stew + " " + steak);
        assertEquals(1, steak, 1e-9);
        assertEquals(0, Fare.quality(8, 12.8, true), 1e-9);
    }

    @Test
    void goodFoodAndDifferentFoodBothCount() {
        List<Set<String>> same = List.of(Set.of("a"), Set.of("a")), varied = List.of(Set.of("a", "b"), Set.of("c", "d"));
        double[] plain = {0, 0}, good = {1, 1};
        assertEquals(0, Fare.eaten(new double[0], List.of()), 1e-9);
        assertEquals(0, Fare.eaten(plain, same), 1e-9);
        assertTrue(Fare.eaten(good, same) > 0 && Fare.eaten(plain, varied) > 0);
        assertEquals(1, Fare.eaten(good, varied), 1e-9);
    }

    @Test
    void eatingWellLiftsTheFedAndNotTheHungry() {
        assertEquals(1 + Fare.LIFT, Fare.lift(1, 1), 1e-9);
        assertEquals(1.2 + Fare.LIFT, Fare.lift(1.2, 1), 1e-9);
        assertEquals(0, Fare.lift(0, 1), 1e-9);
        assertEquals(0.7, Fare.lift(0.7, 0), 1e-9);
    }
}
