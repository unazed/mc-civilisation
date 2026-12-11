package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
