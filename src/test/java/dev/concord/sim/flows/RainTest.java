package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RainTest {
    @Test
    void aGameDayOfRainIsSixtyLitresASquareMetre() {
        assertEquals(60, Rain.caught(1, 1, 1200, 1e9), 1e-9);
        assertEquals(4 * 60 * 0.5, Rain.caught(4, 0.5, 1200, 1e9), 1e-9);
    }

    @Test
    void aFullTankCatchesNoMoreThanItsRoom() {
        assertEquals(0.02, Rain.caught(9, 1, 1, 0.02), 1e-12);
        assertEquals(0, Rain.caught(9, 1, 1, -3), 0);
        assertEquals(0, Rain.caught(9, 0, 1, 100), 0);
    }
}
