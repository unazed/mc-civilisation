package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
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

    @Test
    void rainThinsWhatTheWaterCarries() {
        assertArrayEquals(new double[]{0.0175, 0.001}, Rain.thinned(new double[]{0.035, 0.002}, 100, 100), 1e-12);
        assertArrayEquals(new double[]{0.035}, Rain.thinned(new double[]{0.035}, 100, 0), 1e-12);
        assertArrayEquals(new double[]{0}, Rain.thinned(new double[]{0.035}, 0, 5), 1e-12);
    }

    @Test
    void rainComesAtTheOutsidesTemperature() {
        assertEquals(290, Rain.mixed(100, 300, 100, 280), 1e-9);
        assertEquals(280, Rain.mixed(0, 300, 5, 280), 1e-9);
    }
}
