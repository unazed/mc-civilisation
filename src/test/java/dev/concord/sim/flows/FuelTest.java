package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FuelTest {
    private static final Fuel COAL = new Fuel("coal", 28, 1, 0.05, 0.3, 0.08, 0.015, 10, 450);
    private static final Fuel ANTHRACITE = new Fuel("anthracite", 31, 1, 0.03, 0.05, 0.05, 0.005, 11, 500);

    @Test
    void wetFuelGivesLess() {
        assertEquals(28 * 0.95 - 2.44 * 0.05, COAL.effective(), 1e-9);
        Fuel green = new Fuel("log", 19, 5, 0.5, 0.8, 0.01, 0, 6, 300);
        assertEquals(19 * 0.5 - 2.44 * 0.5, green.effective(), 1e-9);
    }

    @Test
    void theAirSetsHowFastItBurns() {
        Fuel.Burn b = COAL.burn(2, 0.01, 10); // 0.1 kg of air: 10 g of coal
        assertEquals(0.01, b.burnt(), 1e-12);
        assertEquals(0.01 * COAL.effective() * 1e6, b.heat(), 1e-6);
        assertEquals(0.01 * 0.08, b.ash(), 1e-12);
        assertEquals(0.5, COAL.burn(0.5, 1, 10).burnt(), 1e-12); // no more than what's there
        assertEquals(Fuel.Burn.NONE, COAL.burn(1, 0, 10));
    }

    @Test
    void volatileFuelsKindleAndAnthraciteDoesnt() {
        assertTrue(COAL.kindles());
        assertFalse(ANTHRACITE.kindles());
    }

    @Test
    void aFuelWithoutDataBurnsLikeItsVanillaTimeSays() {
        Fuel f = Fuel.fromBurnTicks("x", 800);
        assertEquals(14, f.mjPerKg(), 1e-9);
        assertTrue(f.kindles());
    }
}
