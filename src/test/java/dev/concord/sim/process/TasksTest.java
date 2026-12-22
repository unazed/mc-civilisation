package dev.concord.sim.process;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TasksTest {
    private static final List<Flow.Edge> EDGES = List.of(
            new Flow.Edge("in:wheat", "q", "wheat", 50, Flow.State.OK),
            new Flow.Edge("q", "o", "flour", 50, Flow.State.STARVED),
            new Flow.Edge("o", "out:bread", "bread", 16, Flow.State.OK));

    private static Tasks.Machine quern(int wheat, int flour, boolean manned) {
        return new Tasks.Machine("q1", "q", Map.of("wheat", wheat, "flour", flour), Map.of("wheat", 64 - wheat), 64, true,
                wheat > 0 && flour < 64, manned);
    }

    private static Tasks.Machine oven(int flour, int bread) {
        return new Tasks.Machine("o1", "o", Map.of("flour", flour, "bread", bread), Map.of("flour", 64 - flour), 64, false, false, false);
    }

    @Test
    void aMachineWantingWaterGetsAPailWhileTheTanksHaveSome() {
        Tasks.Machine trough = new Tasks.Machine("t1", "t", Map.of(), Map.of(), 64, true, false, false, 4, 4, Set.of());
        List<Tasks.Task> b = Tasks.board(List.of(trough), List.of(), Map.of(), 32, Set.of(), 500, 10);
        assertEquals(1, b.size());
        assertEquals(Tasks.Kind.WATER, b.get(0).kind());
        assertEquals(4, b.get(0).amount()); // no more than it wants
        assertEquals(List.of("water|t1"), Tasks.claims(b.get(0)));
        assertTrue(Tasks.board(List.of(trough), List.of(), Map.of(), 32, Set.of(), 0, 10).isEmpty()); // dry tanks
        assertTrue(Tasks.board(List.of(trough), List.of(), Map.of(), 32, Set.of("water|t1"), 500, 10).isEmpty()); // somebody's on it
        Tasks.Machine plumbed = new Tasks.Machine("t1", "t", Map.of(), Map.of(), 64, true, false, false);
        assertTrue(Tasks.board(List.of(plumbed), List.of(), Map.of(), 32, Set.of(), 500, 10).isEmpty());
    }

    @Test
    void flourWaitingAndAnOvenWithRoomIsTheJob() {
        List<Tasks.Task> b = Tasks.board(List.of(quern(10, 20, true), oven(0, 0)), EDGES, Map.of("wheat", 100L), 32, Set.of());
        assertEquals(Tasks.Kind.MOVE, b.get(0).kind()); // an empty oven is the most pressing
        assertEquals(20, b.get(0).amount());
    }

    @Test
    void whatsLeftFromAnotherRecipeGoesToWhoeverTakesItElseOut() {
        // A quern no longer on flour: no line carries it from there.
        List<Flow.Edge> edges = List.of(new Flow.Edge("in:flour", "o", "flour", 50, Flow.State.OK));
        Tasks.Machine left = new Tasks.Machine("q1", "q", Map.of("flour", 20), Map.of(), 64, true, false, false, 0, 0, Set.of("flour"));
        List<Tasks.Task> b = Tasks.board(List.of(left, oven(60, 0)), edges, Map.of(), 32, Set.of());
        assertEquals(1, b.size(), b.toString());
        assertEquals(Tasks.Kind.MOVE, b.get(0).kind());
        assertEquals(4, b.get(0).amount());
        assertTrue(Tasks.board(List.of(left, oven(64, 0)), edges, Map.of(), 32, Set.of()).isEmpty()); // full for now: it waits
        b = Tasks.board(List.of(left), List.of(), Map.of(), 32, Set.of());
        assertEquals(Tasks.Kind.HAUL, b.get(0).kind()); // nobody here wants it
        assertEquals(20, b.get(0).amount());
    }

    @Test
    void ofTwoMakersTheFullerIsEmptiedFirst() {
        Tasks.Machine few = quern(0, 1, true), many = new Tasks.Machine("q2", "q", Map.of("flour", 26), Map.of(), 64, true, false, true);
        assertEquals("q2", Tasks.board(List.of(few, many, oven(0, 0)), EDGES, Map.of(), 32, Set.of()).get(0).from());
    }

    @Test
    void nothingToTakeOrNowhereToPutItMeansNoTask() {
        List<Tasks.Task> b = Tasks.board(List.of(quern(64, 0, true), oven(64, 0)), EDGES, Map.of(), 32, Set.of());
        assertTrue(b.isEmpty(), b.toString());
    }

    @Test
    void aHandMachineWithNobodyAtItWantsWorking() {
        List<Tasks.Task> b = Tasks.board(List.of(quern(5, 0, false), oven(30, 0)), EDGES, Map.of(), 32, Set.of());
        assertEquals(Tasks.Kind.WORK, b.get(0).kind());
    }

    @Test
    void breadOnlyLeavesPastWhatsTakenInsideAndClaimsKeepTasksApart() {
        List<Tasks.Task> b = Tasks.board(List.of(quern(0, 0, true), oven(0, 12)), EDGES, Map.of("wheat", 5L), 32, Set.of());
        assertTrue(b.stream().anyMatch(t -> t.kind() == Tasks.Kind.HAUL && t.amount() == 12));
        Tasks.Task fetch = b.stream().filter(t -> t.kind() == Tasks.Kind.FETCH).findFirst().orElseThrow();
        assertEquals(5, fetch.amount()); // as much as the stores have
        List<Tasks.Task> again = Tasks.board(List.of(quern(0, 0, true), oven(0, 12)), EDGES, Map.of("wheat", 5L), 32,
                Set.copyOf(Tasks.claims(fetch)));
        assertTrue(again.stream().noneMatch(t -> t.kind() == Tasks.Kind.FETCH));
    }
}
