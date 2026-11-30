package dev.concord.sim;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JobAllocationTest {
    private static JobAllocation.Worker w(String id, long arrived, String current) {
        return new JobAllocation.Worker(id, arrived, Map.of(), current, false);
    }

    @Test
    void fillsByPriorityThenKind() {
        var farm = new JobAllocation.Workplace("farm", 1, JobAllocation.NORMAL, 0, "farmer");
        var desk = new JobAllocation.Workplace("desk", 1, JobAllocation.HIGH, 1, "scholar");
        Map<String, String> j = JobAllocation.allocate(List.of(farm, desk), List.of(w("a", 1, null), w("b", 2, null)));
        // The high-priority desk takes the longest-serving villager.
        assertEquals("desk", j.get("a"));
        assertEquals("farm", j.get("b"));
    }

    @Test
    void experienceWinsOverTenure() {
        var desk = new JobAllocation.Workplace("desk", 1, JobAllocation.NORMAL, 1, "scholar");
        var old = w("old", 1, null);
        var scholar = new JobAllocation.Worker("scholar", 9, Map.of("scholar", 50000L), null, false);
        assertEquals("desk", JobAllocation.allocate(List.of(desk), List.of(old, scholar)).get("scholar"));
    }

    @Test
    void nobodyMovesWithoutAReason() {
        var a = new JobAllocation.Workplace("a", 1, JobAllocation.NORMAL, 0, "farmer");
        var b = new JobAllocation.Workplace("b", 1, JobAllocation.NORMAL, 0, "farmer");
        // The longest-serving villager stays at b even though a comes first.
        Map<String, String> j = JobAllocation.allocate(List.of(a, b), List.of(w("old", 1, "b"), w("new", 2, null)));
        assertEquals("b", j.get("old"));
        assertEquals("a", j.get("new"));
    }

    @Test
    void higherPriorityBumpsTheNewestFromLower() {
        var low = new JobAllocation.Workplace("low", 2, JobAllocation.LOW, 0, "farmer");
        var high = new JobAllocation.Workplace("high", 1, JobAllocation.HIGH, 0, "farmer");
        Map<String, String> j = JobAllocation.allocate(List.of(low, high), List.of(w("old", 1, "low"), w("new", 2, "low")));
        assertEquals("high", j.get("new"));
        assertEquals("low", j.get("old"));
    }

    @Test
    void pinnedNeverMoveAndCapsTrim() {
        var capped = new JobAllocation.Workplace("farm", 1, JobAllocation.LOW, 0, "farmer");
        var high = new JobAllocation.Workplace("desk", 1, JobAllocation.HIGH, 1, "scholar");
        var pinned = new JobAllocation.Worker("p", 5, Map.of(), "farm", true);
        Map<String, String> j = JobAllocation.allocate(List.of(capped, high), List.of(pinned, w("x", 1, "farm")));
        assertEquals("farm", j.get("p"));
        // x was over the cap at the farm, so it's free for the desk.
        assertEquals("desk", j.get("x"));
    }

    @Test
    void goneWorkplacesFreeTheirWorkers() {
        Map<String, String> j = JobAllocation.allocate(List.of(), List.of(w("a", 1, "gone")));
        assertTrue(j.get("a") == null);
    }
}
