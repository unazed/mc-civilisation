package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ParcelTest {
    @Test
    void mixingWeighsEverythingByMass() {
        Parcel hot = new Parcel("water", 50, 372, new double[]{0.02, 0, 0}), cold = new Parcel("water", 50, 288, new double[]{0, 0, 0.025});
        Parcel both = hot.plus(cold);
        assertEquals(100, both.kg(), 1e-12);
        assertEquals(330, both.kelvin(), 1e-9);
        assertArrayEquals(new double[]{0.01, 0, 0.0125}, both.shares(), 1e-12);
        // Into nothing: it's what was poured.
        Parcel poured = Parcel.none("water").plus(new Parcel("water", 5, 300, new double[]{0, 0.05}));
        assertEquals(300, poured.kelvin(), 1e-12);
        assertArrayEquals(new double[]{0, 0.05}, poured.shares(), 1e-12);
        assertThrows(IllegalArgumentException.class, () -> hot.plus(Parcel.of("tar", 1, 300)));
    }

    @Test
    void aPartIsAlikeInAllButMass() {
        Parcel p = new Parcel("water", 10, 372, new double[]{0.035});
        Parcel taken = p.part(4), left = p.less(4);
        assertEquals(4, taken.kg(), 1e-12);
        assertEquals(6, left.kg(), 1e-12);
        assertEquals(372, taken.kelvin(), 0);
        assertEquals(0.035, left.share(0), 0);
        assertEquals(10, p.part(99).kg(), 1e-12);
        assertEquals(0, p.less(99).kg(), 1e-12);
        // Taken and put back, it's what it was.
        assertEquals(p.kg(), left.plus(taken).kg(), 1e-12);
        assertEquals(p.kelvin(), left.plus(taken).kelvin(), 1e-9);
    }

    @Test
    void whatAProcessDoesToIt() {
        Parcel used = new Parcel("water", 5, 372, new double[]{0.01});
        Parcel off = used.carrying(2, 0.05, 3);
        assertArrayEquals(new double[]{0.01, 0, 0.05}, off.shares(), 1e-12);
        assertEquals(372, off.kelvin(), 0);
        assertEquals(288 + 84 / Math.E, used.stood(288, 600, 600).kelvin(), 1e-9);
    }

    /** Mass, each carried thing and heat, in against out. */
    private static void balanced(Parcel in, double joules, Parcel.Change out) {
        assertEquals(in.kg(), out.kg(), 1e-9 * Math.max(1, in.kg()));
        assertEquals(in.enthalpy() + joules, out.enthalpy(), 1e-6 * Math.max(1, Math.abs(in.enthalpy()) + Math.abs(joules)));
        Fluid f = Fluid.of(in.fluid());
        for (int i = 0; i < f.carries().size(); i++) {
            String what = f.carries().get(i);
            double had = in.kg() * in.share(i);
            double has = out.liquid().kg() * out.liquid().share(Fluid.of(out.liquid().fluid()).share(what))
                    + out.vapour().kg() * out.vapour().share(Fluid.of(out.vapour().fluid()).share(what));
            assertEquals(had, has, 1e-9 * Math.max(1, had), what);
        }
    }

    @Test
    void waterWarmsThenBoilsAndTheSteamHoldsTheHeat() {
        Parcel water = Parcel.of("water", 10, 293.15);
        // 10 kg from 20 °C to the boil is 3349 kJ: less than that only warms it.
        Parcel.Change warm = water.heated(1e6);
        assertEquals(0, warm.vapour().kg(), 1e-12);
        assertEquals(293.15 + 1e6 / (10 * 4186), warm.liquid().kelvin(), 1e-9);
        balanced(water, 1e6, warm);
        // 2257 kJ more than that boils a kilogram, at 100 °C.
        Parcel.Change boiled = water.heated(10 * 4186 * 80 + 2.257e6);
        assertEquals(1, boiled.vapour().kg(), 1e-3); // the steam tables' fit puts the boil a hair under 100 °C
        assertEquals("steam", boiled.vapour().fluid());
        assertEquals(373.15, boiled.vapour().kelvin(), 0.05);
        assertEquals(9, boiled.liquid().kg(), 1e-3);
        balanced(water, 10 * 4186 * 80 + 2.257e6, boiled);
        // And far more than boils it all leaves superheated steam.
        Parcel.Change dry = water.heated(40e6);
        assertEquals(0, dry.liquid().kg(), 1e-9);
        assertTrue(dry.vapour().kelvin() > 373.15 + 100);
        balanced(water, 40e6, dry);
    }

    @Test
    void whatStaysStaysAndWhatBoilsOffGoesWithTheSteam() {
        // Sea water with a little ammonia: half boiled away.
        Parcel brine = new Parcel("water", 100, 373.15, new double[]{0.035, 0.002, 0.01});
        Parcel.Change half = brine.heated(50 * 2.257e6);
        balanced(brine, 50 * 2.257e6, half);
        assertEquals(3.5, half.liquid().kg() * half.liquid().share(0), 1e-9); // all the salt
        assertEquals(1.0, half.liquid().kg() * half.liquid().share(2), 1e-9); // all the silt
        assertTrue(half.liquid().share(0) > 0.06, "salt " + half.liquid().share(0));
        // The steam's ten times as strong in ammonia as the water was, so most of it's gone over.
        assertTrue(half.vapour().share(0) > 0.003, "ammonia in the steam " + half.vapour().share(0));
        assertTrue(half.liquid().share(1) < 0.001, "ammonia left " + half.liquid().share(1));
        // Boiled dry: salt and silt are all that's left, every bit of the ammonia's in the steam.
        Parcel.Change dry = brine.heated(1e9);
        balanced(brine, 1e9, dry);
        assertEquals(4.5, dry.liquid().kg(), 1e-9);
        assertEquals(0.2, dry.vapour().kg() * dry.vapour().share(0), 1e-9);
    }

    @Test
    void steamCoolsThenCondensesCarryingWhatItCarried() {
        Parcel steam = new Parcel("steam", 2, 443.15, 600e3, new double[]{0.01});
        Parcel.Change some = steam.cooled(1e6);
        balanced(steam, -1e6, some);
        assertTrue(some.liquid().kg() > 0.3 && some.liquid().kg() < 0.6, "condensed " + some.liquid().kg());
        // It condenses where water boils at 600 kPa (159 °C), not at 100 °C.
        assertEquals(Boiler.boiling(600e3), some.liquid().kelvin(), 1e-9);
        assertEquals(0.01, some.liquid().share(Fluid.WATER.share("ammonia")), 1e-12);
        Parcel.Change all = steam.cooled(5e6);
        balanced(steam, -5e6, all);
        assertEquals(2, all.liquid().kg(), 1e-9);
        assertTrue(all.liquid().kelvin() < Boiler.boiling(600e3));
        // Boiling and condensing are each other's undoing.
        Parcel water = Parcel.of("water", 5, 300).at(300e3);
        Parcel.Change up = water.heated(8e6);
        Parcel.Change down = up.vapour().cooled(up.vapour().enthalpy() - Parcel.of("water", up.vapour().kg(), 300).enthalpy());
        assertEquals(300, down.liquid().kelvin(), 1e-6);
        assertEquals(up.vapour().kg(), down.liquid().kg(), 1e-9);
    }

    @Test
    void hotWaterLetDownFlashesByItsOwnHeat() {
        // Water at 150 °C under its own 476 kPa, let out to the air: about a tenth flashes, the rest is at 100 °C.
        Parcel drum = Parcel.of("water", 100, 423.15).at(476e3);
        assertEquals(0, drum.heated(0).vapour().kg(), 1e-9);
        Parcel out = drum.at(Fluid.ATMOSPHERE);
        assertEquals(drum.enthalpy(), out.enthalpy(), 1e-6);
        Parcel.Change flashed = out.heated(0);
        balanced(out, 0, flashed);
        assertEquals(9.3, flashed.vapour().kg(), 0.3);
        assertEquals(373.15, flashed.liquid().kelvin(), 0.05);
    }

    @Test
    void aGasDoingWorkCoolsByExactlyThatWork() {
        Parcel steam = new Parcel("steam", 1, 443.15, 600e3, new double[1]);
        // Through a valve: no work, as warm as before, as much heat in it.
        assertEquals(steam.enthalpy(), steam.at(100e3).enthalpy(), 1e-6);
        Parcel.Worked w = steam.expanded(100e3, 0.8);
        assertTrue(w.joules() > 100e3 && w.joules() < 400e3, "work " + w.joules());
        assertEquals(steam.enthalpy(), w.left().enthalpy() + w.joules(), 1e-6);
        assertTrue(w.left().kelvin() < steam.kelvin());
        assertEquals(0, steam.expanded(700e3, 0.8).joules(), 1e-12);
    }

    @Test
    void steamThatDidWorkLeavesWetAndHoldsTheRest() {
        // A kilogram at 600 kPa and 170 °C through a cylinder that took 240 kJ from it (15 kg a kWh), out to the air.
        Parcel steam = new Parcel("steam", 1, 443.15, 701e3, new double[1]);
        Parcel.Worked w = steam.worked(Fluid.ATMOSPHERE, 240e3);
        assertEquals(240e3, w.joules(), 1e-6);
        assertEquals(steam.enthalpy(), w.left().enthalpy() + 240e3, 1e-6);
        // That leaves it colder than steam can be at the air's pressure: some of it's water, the rest at the boil.
        assertTrue(w.left().kelvin() < 373);
        Parcel.Change wet = w.left().cooled(0);
        balanced(w.left(), 0, wet);
        assertEquals(Boiler.boiling(Fluid.ATMOSPHERE), wet.vapour().kelvin(), 1e-9);
        assertTrue(wet.liquid().kg() > 0.02 && wet.liquid().kg() < 0.08, "wet " + wet.liquid().kg());
        // More than an ideal engine could take isn't given.
        assertEquals(steam.expanded(Fluid.ATMOSPHERE, 1).joules(), steam.worked(Fluid.ATMOSPHERE, 1e9).joules(), 1e-6);
    }

    @Test
    void rawGasCooledShedsItsTarAndItsWaterWithTheAmmoniaInIt() {
        Fluid g = Fluid.COAL_GAS;
        double[] shares = new double[g.shares()];
        shares[g.share("tar")] = 0.08;
        shares[g.share("ammonia")] = 0.01;
        shares[g.share("water")] = 0.2;
        Parcel raw = new Parcel("coal_gas", 1, 1073.15, Fluid.ATMOSPHERE, shares);
        Parcel.Shed cool = raw.shed(308.15);
        // Mass, and each thing it carried, is in the gas left or in what fell.
        double kg = cool.gas().kg(), tar = cool.gas().kg() * cool.gas().share(g.share("tar")), nh3 = cool.gas().kg() * cool.gas().share(g.share("ammonia")),
                water = cool.gas().kg() * cool.gas().share(g.share("water")), fellTar = 0, fellWater = 0;
        for (Parcel p : cool.fell()) {
            kg += p.kg();
            assertEquals(308.15, p.kelvin(), 1e-9);
            if (p.fluid().equals("tar")) {
                tar += p.kg();
                fellTar = p.kg();
            } else {
                double a = p.kg() * p.share(Fluid.WATER.share("ammonia"));
                nh3 += a;
                water += p.kg() - a;
                fellWater = p.kg() - a;
            }
        }
        assertEquals(1, kg, 1e-12);
        assertEquals(0.08, tar, 1e-12);
        assertEquals(0.01, nh3, 1e-12);
        assertEquals(0.2, water, 1e-12);
        assertTrue(fellTar > 0.07 && fellWater > 0.1, "tar " + fellTar + ", water " + fellWater);
        // The heat given up: the gas's own cooling, the tar's, and the water's at what it condenses with there.
        assertEquals(1 * g.specificHeat() * (1073.15 - 308.15) + fellTar * 3e5 + fellWater * Phase.WATER.latent(308.15, Fluid.WATER, Fluid.STEAM), cool.joules(), 1e-6);
        // In two steps it sheds what it does in one; the tar that fell half way is still as hot as it fell, and holds the difference.
        Parcel.Shed half = raw.shed(500), rest = half.gas().shed(308.15);
        assertEquals(cool.gas().kg(), rest.gas().kg(), 1e-12);
        assertEquals(cool.joules(), half.joules() + rest.joules() + half.fell().get(0).kg() * g.specificHeat() * (500 - 308.15), 1e-6);
        // Warmed, nothing falls.
        assertTrue(cool.gas().shed(600).fell().isEmpty());
    }
}
