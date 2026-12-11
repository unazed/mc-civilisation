package dev.concord.sim;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class FormulasTest {
    @Test
    void aFluidCarryingThingsAddsTheirs() {
        assertEquals("H₂O", Formulas.mixed("water", List.of()));
        assertEquals("H₂O + NaCl + SiO₂?", Formulas.mixed("water", List.of("salt", "silt")));
        assertEquals("H₂ + CH₄ + CO + NH₃ + H₂O", Formulas.mixed("coal_gas", List.of("ammonia", "water")));
        assertNull(Formulas.mixed("brine", List.of()));
    }

    @Test
    void aMixtureIsMarkedWithAQuery() {
        assertEquals("SnO₂", Formulas.item("concord:cassiterite"));
        assertEquals("C₂H₂O?", Formulas.item("concord:peat"));
        assertEquals("C₇H₈O?", Formulas.fluid("creosote"));
        assertNull(Formulas.item("minecraft:stick"));
    }
}
