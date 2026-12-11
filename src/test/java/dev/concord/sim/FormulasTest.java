package dev.concord.sim;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class FormulasTest {
    @Test
    void aFluidCarryingThingsAddsTheirs() {
        assertEquals("H₂O", Formulas.mixed("water", List.of()));
        assertEquals("H₂O + NaCl + SiO₂", Formulas.mixed("water", List.of("salt", "silt")));
        assertEquals("H₂ + CH₄ + CO + NH₃ + H₂O", Formulas.mixed("coal_gas", List.of("tar", "ammonia", "water")));
        assertNull(Formulas.mixed("tar", List.of()));
    }

    @Test
    void aMixtureWithNoHonestFormulaHasNone() {
        assertEquals("SnO₂", Formulas.item("concord:cassiterite"));
        assertNull(Formulas.item("concord:peat"));
        assertNull(Formulas.fluid("creosote"));
    }
}
