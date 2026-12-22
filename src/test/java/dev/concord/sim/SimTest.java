package dev.concord.sim;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SimTest {
    private static final long[] TENURE = {10, 30, 20};
    private static final double[] FED = {0.9, 0.2, 0.5};

    @Test
    void enoughFoodFeedsEveryone() {
        assertArrayEquals(new double[]{1, 1, 1}, Portioning.split("fair", TENURE, FED, 20, 5), 1e-9);
    }

    @Test
    void fairShareSplitsEvenly() {
        assertArrayEquals(new double[]{0.6, 0.6, 0.6}, Portioning.split("fair", TENURE, FED, 9, 5), 1e-9);
    }

    @Test
    void tenureFeedsLongestServingFirst() {
        // 9 points: villager 1 (30) gets a full meal, villager 2 (20) gets 4/5, villager 0 nothing.
        assertArrayEquals(new double[]{0, 1, 0.8}, Portioning.split("tenure", TENURE, FED, 9, 5), 1e-9);
    }

    @Test
    void hungriestEatFirst() {
        assertArrayEquals(new double[]{0, 1, 0.8}, Portioning.split("hungriest", TENURE, FED, 9, 5), 1e-9);
        assertArrayEquals(new double[]{0, 0.4, 0}, Portioning.split("hungriest", TENURE, FED, 2, 5), 1e-9);
    }

    @Test
    void unknownPolicyFallsBackToFair() {
        assertArrayEquals(new double[]{0.6, 0.6, 0.6}, Portioning.split("???", TENURE, FED, 9, 5), 1e-9);
    }

    @Test
    void loyaltyScoreAndBands() {
        assertEquals(100, Loyalty.Factors.amenitiesMet(1, 1, 1, 1).score(), 1e-9);
        assertEquals(Loyalty.Band.CONTENT, Loyalty.band(100));
        assertEquals(90, Loyalty.Factors.amenitiesMet(1, 1, 1, 0).score(), 1e-9);
        assertEquals(70, Loyalty.Factors.amenitiesMet(0, 1, 1, 1).score(), 1e-9);
        assertEquals(Loyalty.Band.UNSETTLED, Loyalty.band(70));
        assertEquals(45, Loyalty.Factors.amenitiesMet(0, 0, 1, 1).score(), 1e-9);
        assertEquals(Loyalty.Band.RESTLESS, Loyalty.band(45));
        assertEquals(Loyalty.Band.THRIVING, Loyalty.band(101));
    }

    @Test
    void historyKeepsTheLastMeals() {
        double[] h = {};
        for (int i = 1; i <= 8; i++) h = Loyalty.remember(h, i / 10.0, 6);
        assertArrayEquals(new double[]{0.3, 0.4, 0.5, 0.6, 0.7, 0.8}, h, 1e-9);
        assertEquals(0.55, Loyalty.foodFactor(h), 1e-9);
        assertEquals(1.0, Loyalty.foodFactor(new double[0]), 1e-9);
    }

    @Test
    void policiesFallBackToDefaults() {
        assertEquals("fair", Policies.get(Map.of(), Policies.PORTIONING));
        assertEquals("tenure", Policies.get(Map.of("portioning", "tenure"), Policies.PORTIONING));
        assertEquals("fair", Policies.get(Map.of("portioning", "nonsense"), Policies.PORTIONING));
    }

    @Test
    void houseCapacityFollowsTheSpaceStandard() {
        assertEquals(0, Housing.capacity(6, 6.5, 3.7));
        assertEquals(1, Housing.capacity(7, 6.5, 3.7));
        assertEquals(1, Housing.capacity(10, 6.5, 3.7));
        assertEquals(2, Housing.capacity(11, 6.5, 3.7));   // 10.2 m² is two people
        assertEquals(6, Housing.capacity(25, 6.5, 3.7));   // a 5 x 5 floor: 6.5 + 5 x 3.7 = 25
        assertEquals(17, Housing.capacity(66, 6.5, 3.7));
        assertEquals(0.65, Housing.quality(0, -5, 25, 6, 6.5, 3.7).factor(), 1e-9);   // dark, freezing, full
        assertEquals(1.2, Housing.quality(12, 21, 50, 6, 6.5, 3.7).factor(), 1e-9);   // bright, warm, roomy
        assertEquals(1.0125 - 0.10 + 0.05, Housing.quality(12, 15, 25, 6, 6.5, 3.7).factor(), 1e-9); // 15 °C is all but warm
    }
}
