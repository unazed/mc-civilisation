package dev.concord.sim;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class FreeTimeTest {
    private static final Map<String, Double> PULL = Map.of("bar", 0.4, "food", 1.0, "notice", 0.4, "nothing", 0.0);
    private static final List<String> ALL = List.of("nothing", "bar", "notice", "food");

    @Test
    void theStrongestThatCanBeMadeWinsAndNothingWeakerIsPlanned() {
        List<String> asked = new ArrayList<>();
        assertEquals("to food", FreeTime.choose(ALL, PULL::get, e -> {
            asked.add(e);
            return "to " + e;
        }));
        assertEquals(List.of("food"), asked);
    }

    @Test
    void oneThatCantBeMadeGivesWayToTheNextAndTiesGoAsListed() {
        assertEquals("to bar", FreeTime.choose(ALL, PULL::get, e -> e.equals("food") ? null : "to " + e));
    }

    @Test
    void anErrandWithNoPullIsNeverGoneOn() {
        assertNull(FreeTime.choose(List.of("nothing"), PULL::get, e -> "to " + e));
    }
}
