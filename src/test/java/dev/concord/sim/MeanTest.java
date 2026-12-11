package dev.concord.sim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MeanTest {
    @Test
    void aPlainMeanStartsAgainOnceTaken() {
        Mean m = new Mean();
        for (int i = 1; i <= 4; i++) m.add(i);
        assertEquals(4, m.count());
        assertEquals(2.5, m.take(), 1e-12);
        assertEquals(0, m.count());
        assertEquals(0, m.take(), 0);
    }

    @Test
    void byWeightAndWhatStandsWithNothingWeighed() {
        Mean m = new Mean();
        m.add(300, 1);
        m.add(360, 3);
        m.add(999, 0); // no flow: its temperature counts for nothing
        assertEquals(345, m.take(288), 1e-12);
        assertEquals(288, m.take(288), 0);
        m.addProduct(2 * 300 + 1 * 330, 3);
        assertEquals(310, m.take(288), 1e-12);
    }
}
