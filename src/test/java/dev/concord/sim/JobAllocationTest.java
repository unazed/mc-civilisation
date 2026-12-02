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
    void aHigherPriorityIsServedFirst() {
        var low = new JobAllocation.Workplace("low", 2, JobAllocation.LOW, 0, "farmer");
        var high = new JobAllocation.Workplace("high", 1, JobAllocation.HIGH, 0, "farmer");
        Map<String, String> j = JobAllocation.allocate(List.of(low, high), List.of(w("old", 1, "low"), w("new", 2, "low")));
        // Between equals the longest-serving goes to the workplace that matters most.
        assertEquals("high", j.get("old"));
        assertEquals("low", j.get("new"));
    }

    private static JobAllocation.Worker skilled(String id, long arrived, String current, Map<String, Long> worked) {
        return new JobAllocation.Worker(id, arrived, worked, current, false);
    }

    @Test
    void aBetterWorkerTakesTheJobFromItsHolder() {
        var farm = new JobAllocation.Workplace("farm", 1, JobAllocation.NORMAL, 0, "farmer");
        var holder = skilled("holder", 1, "farm", Map.of("farmer", 100L));
        var better = skilled("better", 9, null, Map.of("farmer", 500L));
        Map<String, String> j = JobAllocation.allocate(List.of(farm), List.of(holder, better));
        assertEquals("farm", j.get("better"));
        assertTrue(j.get("holder") == null);
    }

    @Test
    void specialistsTakeTheirOwnWorkAndTheRestFloat() {
        var farm = new JobAllocation.Workplace("farm", 1, JobAllocation.NORMAL, 0, "farmer");
        var bakery = new JobAllocation.Workplace("bakery", 1, JobAllocation.NORMAL, 1, "baker");
        // The baker has served longest and nobody's a farmer: the farm comes first by kind, but takes the novice.
        var baker = skilled("baker", 1, null, Map.of("baker", 900L));
        Map<String, String> j = JobAllocation.allocate(List.of(farm, bakery), List.of(baker, w("novice", 5, null)));
        assertEquals("bakery", j.get("baker"));
        assertEquals("farm", j.get("novice"));
    }

    @Test
    void aSpecialistWhoseWorkIsFullFloats() {
        var farm = new JobAllocation.Workplace("farm", 1, JobAllocation.NORMAL, 0, "farmer");
        var bakery = new JobAllocation.Workplace("bakery", 1, JobAllocation.NORMAL, 1, "baker");
        var best = skilled("best", 5, null, Map.of("farmer", 900L));
        var good = skilled("good", 1, null, Map.of("farmer", 300L));
        Map<String, String> j = JobAllocation.allocate(List.of(farm, bakery), List.of(best, good));
        assertEquals("farm", j.get("best"));
        assertEquals("bakery", j.get("good"));
    }

    @Test
    void aHigherPriorityTakesAnothersSpecialistOnlyWhenNobodyElseIsFree() {
        var farm = new JobAllocation.Workplace("farm", 1, JobAllocation.HIGH, 0, "farmer");
        var bakery = new JobAllocation.Workplace("bakery", 1, JobAllocation.NORMAL, 1, "baker");
        var baker = skilled("baker", 1, "bakery", Map.of("baker", 900L));
        // With a novice about, the baker keeps to the bakery.
        Map<String, String> both = JobAllocation.allocate(List.of(farm, bakery), List.of(baker, w("novice", 5, null)));
        assertEquals("bakery", both.get("baker"));
        assertEquals("farm", both.get("novice"));
        // Alone, the farm matters more.
        assertEquals("farm", JobAllocation.allocate(List.of(farm, bakery), List.of(baker)).get("baker"));
    }

    @Test
    void itSettles() {
        var farm = new JobAllocation.Workplace("farm", 2, JobAllocation.NORMAL, 0, "farmer");
        var bakery = new JobAllocation.Workplace("bakery", 1, JobAllocation.NORMAL, 1, "baker");
        var desk = new JobAllocation.Workplace("desk", 1, JobAllocation.HIGH, 2, "scholar");
        List<JobAllocation.Workplace> places = List.of(farm, bakery, desk);
        List<JobAllocation.Worker> first = List.of(w("a", 1, null), w("b", 2, null), w("c", 3, null),
                skilled("d", 4, null, Map.of("baker", 10L)), w("e", 5, null));
        Map<String, String> once = JobAllocation.allocate(places, first);
        List<JobAllocation.Worker> again = new java.util.ArrayList<>();
        for (JobAllocation.Worker v : first) again.add(new JobAllocation.Worker(v.id(), v.arrived(), v.worked(), once.get(v.id()), false));
        // Run again from where it left them: nobody moves.
        assertEquals(once, JobAllocation.allocate(places, again));
        assertEquals("bakery", once.get("d"));
        assertTrue(once.get("e") == null); // four openings, five villagers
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
