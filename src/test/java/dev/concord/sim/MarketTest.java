package dev.concord.sim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketTest {
    private static final Market.Params P = new Market.Params(3, 0.5, 0.5, 3);

    @Test
    void comfortableCoverIsWorthItsLabour() {
        assertEquals(1, Market.scarcity(30, 10, P), 1e-9);
    }

    @Test
    void shortagesRaiseValueAndGlutsLowerIt() {
        assertEquals(Math.sqrt(3), Market.scarcity(10, 10, P), 1e-9);
        assertEquals(0.5, Market.scarcity(1000, 1, P), 1e-9);
        assertEquals(3, Market.scarcity(0, 10, P), 1e-9);
        assertEquals(0.5, Market.scarcity(50, 0, P), 1e-9); // nobody uses it
    }

    @Test
    void goingWageIsTheLargerOfFoodAndShare() {
        assertEquals(2.4, Market.goingWage(1, 8, 0.3), 1e-9);
        assertEquals(1.5, Market.goingWage(1.5, 2, 0.3), 1e-9);
    }

    @Test
    void payRatioIsCapped() {
        assertEquals(0.5, Market.payRatio(1.2, 2.4, 1.25), 1e-9);
        assertEquals(1.25, Market.payRatio(10, 2, 1.25), 1e-9);
        assertEquals(1, Market.payRatio(0, 0, 1.25), 1e-9);
        assertEquals(1, Market.payFactor(new double[0]), 1e-9);
    }

    @Test
    void blendSmooths() {
        assertEquals(10, Market.blend(0, 10, 0.3, true), 1e-9);
        assertEquals(7, Market.blend(10, 0, 0.3, false), 1e-9);
        assertTrue(Market.hoursPerUnit(8, 48) > 0.16);
        assertEquals(0, Market.hoursPerUnit(8, 0), 1e-9);
    }

    @Test
    void loyaltyCountsPay() {
        assertEquals(100, Loyalty.Factors.amenitiesMet(1, 1, 1, 1).score(), 1e-9);
        assertEquals(75, Loyalty.Factors.amenitiesMet(1, 1, 0, 1).score(), 1e-9);
        // Starving and homeless but overpaid: money can't make up for food and shelter.
        assertEquals(51.25, Loyalty.Factors.amenitiesMet(0, 0, 1.25, 1).score(), 1e-9);
    }

    @Test
    void splitWantsGivesNoOneMoreThanTheyWant() {
        double[] got = Portioning.splitWants("fair", new long[]{1, 2}, new double[]{1, 1}, new double[]{1, 0.5}, 3);
        assertEquals(1, got[0], 1e-9);
        assertEquals(0.5, got[1], 1e-9);
        got = Portioning.splitWants("fair", new long[]{1, 2}, new double[]{1, 1}, new double[]{1, 1}, 1);
        assertEquals(0.5, got[0], 1e-9);
        got = Portioning.splitWants("tenure", new long[]{1, 2}, new double[]{1, 1}, new double[]{1, 1}, 1.5);
        assertEquals(0.5, got[0], 1e-9);
        assertEquals(1, got[1], 1e-9);
    }
}
