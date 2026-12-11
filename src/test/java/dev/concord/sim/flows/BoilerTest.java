package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BoilerTest {
    private static final double C = Boiler.ZERO;

    private static Boiler.Inputs fire(double watts) {
        return new Boiler.Inputs(watts, 0, 0, 0, C + 15, Boiler.VALVE_SET, true, false);
    }

    @Test
    void saturationFollowsTheSteamTables() {
        // IAPWS-IF97: 101.42 kPa at 100 °C, 198.67 at 120, 476.16 at 150, 1554.9 at 200.
        assertEquals(101_420, Boiler.saturation(C + 100), 1_500);
        assertEquals(198_670, Boiler.saturation(C + 120), 198_670 * 0.015);
        assertEquals(476_160, Boiler.saturation(C + 150), 476_160 * 0.015);
        assertEquals(1_554_900, Boiler.saturation(C + 200), 1_554_900 * 0.02);
        for (double k = C + 20; k < C + 300; k += 7) assertEquals(k, Boiler.boiling(Boiler.saturation(k)), 0.05);
        // Steam tables: 2257 kJ/kg at 100 °C, 2114 at 150.
        assertEquals(2.257e6, Boiler.latent(C + 100), 1);
        assertEquals(2.114e6, Boiler.latent(C + 150), 2.114e6 * 0.02); // the parcel's: Kirchhoff, 1.6% over the tables here
    }

    @Test
    void heatIsKeptThroughBoiling() {
        Boiler.Drum d = Boiler.Drum.of(8, 4000, C + 15);
        double before = d.heat;
        double watts = 200_000, given = 0;
        for (int i = 0; i < 4 * 3600; i++) {
            Boiler.step(d, new Boiler.Inputs(watts, 0, 0, 0, C + 15, 0, false, false), 1);
            given += watts;
        }
        assertEquals(before + given, d.heat, 1);
        assertEquals(4000, d.mass, 1e-9);
        // Closed and hard-fired for hours: well past boiling, all its water and steam still in it.
        assertTrue(d.kelvin() > C + 150, "it boiled on up: " + (d.kelvin() - C));
        assertEquals(Boiler.saturation(d.kelvin()) - 101_325, d.gauge(), 1);
    }

    @Test
    void underBoilingItOnlyWarms() {
        Boiler.Drum d = Boiler.Drum.of(4, 2000, C + 15);
        double c = 2000 * Boiler.WATER_HEAT + 4 * Boiler.METAL;
        Boiler.step(d, fire(c * 10), 1);
        assertEquals(C + 25, d.kelvin(), 1e-6);
        assertEquals(0, d.gauge());
        assertEquals(0, d.steam());
    }

    @Test
    void atBoilingTheSteamDrivesTheAirOutBeforeThePressureClimbs() {
        Boiler.Drum d = Boiler.Drum.of(4, 2000, C + 99.99);
        // Steam room 1.6 m³: about 0.94 kg of steam at the outside's pressure, 2.1 MJ to raise.
        Boiler.step(d, fire(1e6), 1);
        assertEquals(Boiler.BOILS, d.kelvin(), 1e-9);
        assertEquals(0, d.gauge());
        assertTrue(d.steam() > 0.3);
        for (int i = 0; i < 4; i++) Boiler.step(d, fire(1e6), 1);
        assertTrue(d.gauge() > 0, "climbing once the air's out");
    }

    @Test
    void aSteadyDrawTakesItsLatentHeat() {
        Boiler.Drum d = Boiler.Drum.of(16, 9000, C + 99.99);
        Boiler.Inputs warm = new Boiler.Inputs(200_000, 0, 0, 0, C + 15, 0, false, false);
        while (d.gauge() < 200_000) Boiler.step(d, warm, 1);
        double k = d.kelvin(), draw = 0.02;
        // Steam leaving takes its water's heat with it, so holding still only takes its latent heat back.
        double watts = draw * Boiler.latent(k);
        double got = 0;
        for (int i = 0; i < 600; i++) got += Boiler.step(d, new Boiler.Inputs(watts, 0, draw, 0, C + 15, 0, false, false), 1).drawn();
        assertEquals(draw * 600, got, 1e-6);
        assertEquals(k, d.kelvin(), 0.05);
        // Half the heat: it cools and its pressure falls as the water gives up its own heat to boil.
        for (int i = 0; i < 1800; i++) Boiler.step(d, new Boiler.Inputs(watts / 2, 0, draw, 0, C + 15, 0, false, false), 1);
        assertTrue(d.kelvin() < k - 0.5);
    }

    @Test
    void feedingColdWaterCoolsIt() {
        Boiler.Drum d = Boiler.Drum.of(8, 4000, C + 99.99);
        while (d.gauge() < 150_000) Boiler.step(d, fire(300_000), 1);
        double k = d.kelvin(), heat = d.heat;
        Boiler.step(d, new Boiler.Inputs(0, 0, 0, 100, C + 15, 0, false, false), 1);
        assertEquals(4100, d.mass, 1e-6);
        assertEquals(heat + 100 * Boiler.WATER_HEAT * 15, d.heat, 1);
        assertTrue(d.kelvin() < k - 1);
    }

    @Test
    void theSafetyValveHoldsItsSetting() {
        Boiler.Drum d = Boiler.Drum.of(8, 4000, C + 99.99);
        double vented = 0;
        for (int i = 0; i < 4000; i++) vented += Boiler.step(d, fire(300_000), 1).vented();
        assertEquals(Boiler.VALVE_SET, d.gauge(), 2_000);
        assertTrue(vented > 100, "it's been letting go: " + vented);
        // Once lifted, what it lets go is what the fire boils: 300 kW over the latent heat.
        double mass = d.mass, k = d.kelvin(), over = 0;
        for (int i = 0; i < 60; i++) over += Boiler.step(d, fire(300_000), 1).vented();
        assertEquals(mass - over, d.mass, 1e-6);
        assertEquals(60 * 300_000 / Boiler.latent(k), over, 2);
    }

    @Test
    void withoutAValveItBursts() {
        Boiler.Drum d = Boiler.Drum.of(8, 4000, C + 99.99);
        Boiler.Inputs shut = new Boiler.Inputs(300_000, 0, 0, 0, C + 15, 0, true, false);
        Boiler.Step s = null;
        for (int i = 0; i < 4 * 3600 && (s == null || !s.burst()); i++) s = Boiler.step(d, shut, 1);
        assertTrue(s.burst());
        assertTrue(d.gauge() > Boiler.RATING);
        assertTrue(s.stored() > 1e7, "a lot of heat to flash off: " + s.stored());
    }

    @Test
    void aDryCrownMeltsThePlugAndVentsIt() {
        Boiler.Drum d = Boiler.Drum.of(8, 4000, C + 99.99);
        while (d.gauge() < 250_000) Boiler.step(d, fire(300_000), 1);
        // The water's below the crown: the fire's 30 kW on that plate goes into the plate.
        Boiler.Inputs dry = new Boiler.Inputs(200_000, 30_000, 0, 0, C + 15, Boiler.VALVE_SET, true, true);
        Boiler.Step s = null;
        for (int i = 0; i < 3600 && (s == null || !s.melted()); i++) s = Boiler.step(d, dry, 1);
        assertTrue(s.melted());
        assertFalse(s.burst());
        assertEquals(0, d.gauge(), 1);
    }

    @Test
    void aDryCrownWithoutAPlugWeakensUntilItGoes() {
        Boiler.Drum d = Boiler.Drum.of(8, 4000, C + 99.99);
        while (d.gauge() < 280_000) Boiler.step(d, fire(300_000), 1);
        // Hard-fired (a blower), dry, no plug: the crown runs hot enough to give at the working pressure.
        Boiler.Inputs dry = new Boiler.Inputs(100_000, 70_000, 0, 0, C + 15, Boiler.VALVE_SET, false, true);
        Boiler.Step s = null;
        for (int i = 0; i < 3600 && (s == null || !s.burst()); i++) s = Boiler.step(d, dry, 1);
        assertTrue(s.burst(), "crown at " + (d.crown - C) + " °C");
        assertTrue(d.gauge() < Boiler.RATING);
    }

    @Test
    void waterFillsLayersFromTheBottom() {
        int[] layers = {4, 4, 2};
        assertEquals(0, Boiler.level(0, layers), 1e-9);
        assertEquals(0.5, Boiler.level(4 * Boiler.ROOM / 2, layers), 1e-9);
        assertEquals(1.5, Boiler.level(4 * Boiler.ROOM * 1.5, layers), 1e-9);
        assertEquals(2.5, Boiler.level(4 * Boiler.ROOM * 2 + Boiler.ROOM, layers), 1e-9);
        assertEquals(3, Boiler.level(100, layers), 1e-9);
    }

    @Test
    void anEmptyDrumHeatedHoldsNoPressure() {
        Boiler.Drum d = Boiler.Drum.of(1, 26, 0, Boiler.ZERO + 15);
        d.heat += 26 * Boiler.METAL * 300; // 300 K hotter: past where water would burst it
        d.settle();
        assertTrue(d.kelvin() > Boiler.ZERO + 250, "" + d.kelvin());
        assertEquals(0, d.gauge(), 1);
    }

    @Test
    void steamWithWaterUnderItIsSaturated() {
        Boiler.Drum d = Boiler.Drum.of(1, 26, 500, Boiler.ZERO + 15);
        d.heat += (500 * Boiler.WATER_HEAT + 26 * Boiler.METAL) * 140;
        d.settle();
        assertEquals(Boiler.saturation(d.kelvin()) - Fluid.ATMOSPHERE, d.gauge(), 2000);
    }

    @Test
    void heatOnADryCrownEndsUpInTheDrum() {
        Boiler.Drum d = Boiler.Drum.of(1, 26, 0, Boiler.ZERO + 15);
        double before = d.heat + d.crown * Boiler.CROWN_HEAT, dry = 50e3, seconds = 600;
        for (int i = 0; i < seconds; i++) Boiler.step(d, new Boiler.Inputs(0, dry, 0, 0, 0, 0, false, true), 1);
        // Every joule the fire put on the crown is in the crown or the drum.
        assertEquals(before + dry * seconds, d.heat + d.crown * Boiler.CROWN_HEAT, 1);
        assertTrue(d.kelvin() > Boiler.ZERO + 15 + 1, "the drum never warmed: " + (d.kelvin() - Boiler.ZERO));
    }

    @Test
    void steamLeavesWhatTheWaterCarriesAndBlowingDownTakesItOut() {
        // 500 kg of sea water (3.5% salt) boiled down: the salt stays, so the water's stronger in it.
        Boiler.Drum d = Boiler.Drum.of(4, 500 * 0.965, Boiler.BOILS);
        d.dissolve(new double[]{17.5});
        assertEquals(0.035, d.fouling(), 1e-4);
        assertEquals(1, Boiler.scale(d.fouling()), 1e-9);
        for (int i = 0; i < 1500; i++) Boiler.step(d, new Boiler.Inputs(400e3, 0, 1, 0, 288.15, 3e5, false, false), 1);
        assertEquals(17.5, d.solids(), 1e-9);
        assertTrue(d.fouling() > 0.05, "fouling " + d.fouling());
        assertTrue(Boiler.scale(d.fouling()) < 1);
        // A tenth of its water blown down takes a tenth of the salt, and that water's heat.
        double water = d.water(), heat = d.heat, k = d.kelvin();
        double went = d.blow(water / 10);
        assertEquals(water / 10, went, 1e-6);
        assertEquals(15.75, d.solids(), 1e-6);
        assertEquals(heat - went * Boiler.WATER_HEAT * (k - Boiler.ZERO), d.heat, 1);
    }

    @Test
    void scaleTellsPastFivePercentAndNoWorseThanHalf() {
        assertEquals(1, Boiler.scale(0), 1e-9);
        assertEquals(1, Boiler.scale(0.05), 1e-9);
        assertEquals(0.75, Boiler.scale(0.15), 1e-9);
        assertEquals(0.5, Boiler.scale(0.25), 1e-9);
        assertEquals(0.5, Boiler.scale(1), 1e-9);
    }

    @Test
    void steamLeavingADrumTakesWhatAParcelOfItHolds() {
        // 5 blocks, 2,000 kg at 150 °C, nothing going in: the heat the drum's short of is the heat of the steam that left, by the parcel's own count.
        Boiler.Drum d = Boiler.Drum.of(5, 2000, C + 100);
        d.heat += (2000 * Boiler.WATER_HEAT + d.metal) * 50;
        d.settle();
        double before = d.heat, k = d.kelvin();
        Boiler.Step s = Boiler.step(d, new Boiler.Inputs(0, 0, 0.1, 0, C + 15, 0, false, false), 1);
        assertEquals(0.1, s.drawn(), 1e-9);
        assertEquals(new Parcel("steam", s.drawn(), k, new double[1]).enthalpy(), before - d.heat, 1e-3);
    }
}
