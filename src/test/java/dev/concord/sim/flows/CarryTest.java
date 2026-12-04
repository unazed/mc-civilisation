package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class CarryTest {
    @Test
    void aRunFoundFromItsOtherEndKeepsItsFlowTheOtherWay() {
        Map<String, Double> flows = new HashMap<>();
        Carry.flows(Map.of(0, List.of(1L, 2L, 3L)), p -> 0.5, flows);
        Map<Integer, Double> set = new HashMap<>();
        Carry.flows(Map.of(7, List.of(3L, 2L, 1L), 8, List.of(4L, 5L)), flows, set::put);
        assertEquals(Map.of(7, -0.5), set);
    }

    @Test
    void aProbeIsKnownByItsPlaceNotItsNumber() {
        String before = Carry.probe(Map.of(0, 10L), Map.of(3, List.of(10L, 11L)), 0, 3);
        String after = Carry.probe(Map.of(5, 10L), Map.of(9, List.of(10L, 11L)), 5, 9);
        assertEquals(before, after);
        assertNotEquals(before, Carry.probe(Map.of(5, 10L), Map.of(9, List.of(10L, 12L)), 5, 9));
    }
}
