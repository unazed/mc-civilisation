package dev.concord.sim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FinancesTest {
    @Test
    void withNothingPutByItsTheirPay() {
        for (double pay : new double[]{0, 0.4, 1, 1.1, 1.25, 1.6}) assertEquals(pay, Finances.factor(pay, 0), 1e-9);
    }

    @Test
    void savingsCoverMissedPayAndWearOffAsTheyGo() {
        assertEquals(1 + Finances.EXTRA, Finances.factor(0, Finances.DAYS), 1e-9);
        double last = Finances.factor(0.2, 20);
        for (double days = 10; days >= 0; days -= 0.5) {
            double f = Finances.factor(0.2, days);
            assertTrue(f <= last, days + " days: " + f);
            last = f;
        }
        assertEquals(0.2, last, 1e-9);
    }

    @Test
    void savingsNeverTakeAnythingAwayNorPassTheCap() {
        assertEquals(Finances.CAP, Finances.factor(1.2, 50), 1e-9);
        assertEquals(1.6, Finances.factor(1.6, 50), 1e-9);
    }

    @Test
    void theySpendMoreFreelyInAStraightLine() {
        assertEquals(0, Finances.ease(0.5), 1e-9);
        assertEquals(0, Finances.ease(Finances.EASY), 1e-9);
        assertEquals(0.5, Finances.ease((Finances.EASY + Finances.CAP) / 2), 1e-9);
        assertEquals(1, Finances.ease(2), 1e-9);
    }
}
