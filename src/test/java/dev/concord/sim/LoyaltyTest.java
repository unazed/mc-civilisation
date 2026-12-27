package dev.concord.sim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LoyaltyTest {
    private static final double[] MET = {1, 1, 1, 1, 1};

    private static Loyalty.Factors with(int i, double v) {
        double[] f = MET.clone();
        f[i] = v;
        return new Loyalty.Factors(f[0], f[1], f[2], f[3], f[4]);
    }

    @Test
    void eachFactorCountsByItsWeight() {
        double[] weights = {Loyalty.FOOD, Loyalty.HOUSING, Loyalty.FINANCES, Loyalty.WORK, Loyalty.WATER};
        for (int i = 0; i < weights.length; i++) {
            assertEquals(100 - weights[i], with(i, 0).score(), 1e-9);
            assertEquals(100 - weights[i] / 2, with(i, 0.5).score(), 1e-9);
        }
        assertEquals(100, Loyalty.FOOD + Loyalty.HOUSING + Loyalty.FINANCES + Loyalty.WORK + Loyalty.AMENITIES, 1e-9);
    }

    @Test
    void amenitiesAreWaterAndThePendingOnes() {
        assertEquals(Loyalty.AMENITIES, new Loyalty.Factors(0, 0, 0, 0, 1).amenities(), 1e-9);
        assertEquals(Loyalty.PENDING, new Loyalty.Factors(0, 0, 0, 0, 0).amenities(), 1e-9);
        // Water is a share: more than a day's isn't more loyal, less than none isn't less.
        assertEquals(Loyalty.AMENITIES, new Loyalty.Factors(0, 0, 0, 0, 3).amenities(), 1e-9);
        assertEquals(Loyalty.PENDING, new Loyalty.Factors(0, 0, 0, 0, -1).amenities(), 1e-9);
        assertEquals(new Loyalty.Factors(0.4, 0.5, 0.6, 0.7, 1).score(), Loyalty.Factors.amenitiesMet(0.4, 0.5, 0.6, 0.7).score(), 1e-12);
    }

    @Test
    void overpaidIsCappedAt110() {
        assertEquals(106.25, with(2, 1.25).score(), 1e-9);
        assertEquals(Loyalty.CAP, new Loyalty.Factors(1.5, 1.5, 1.5, 1.5, 1).score(), 1e-9);
    }
}
