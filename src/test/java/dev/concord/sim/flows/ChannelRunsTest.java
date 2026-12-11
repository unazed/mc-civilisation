package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ChannelRunsTest {
    private static final int NORTH = 1 << 2, SOUTH = 1 << 3, WEST = 1 << 4, EAST = 1 << 5;
    private final Map<Long, Integer> sides = new HashMap<>();

    private static long c(int x, int z) {
        return Cells.pack(x, 0, z);
    }

    private Map<Long, List<Long>> runs() {
        return ChannelRuns.runs(sides.keySet(), sides::get);
    }

    @Test
    void channelsOpenToEachOtherAreOneRunKeptByItsLeastCell() {
        sides.put(c(0, 0), EAST);
        sides.put(c(1, 0), WEST | EAST);
        sides.put(c(2, 0), WEST);
        Map<Long, List<Long>> runs = runs();
        assertEquals(Set.of(c(0, 0)), runs.keySet());
        assertEquals(List.of(c(0, 0), c(1, 0), c(2, 0)), runs.get(c(0, 0)));
    }

    @Test
    void oneSideShutPartsThem() {
        sides.put(c(0, 0), EAST);
        sides.put(c(1, 0), EAST); // shut toward the first, though the first is open to it
        sides.put(c(2, 0), WEST);
        Map<Long, List<Long>> runs = runs();
        assertEquals(2, runs.size());
        assertEquals(List.of(c(0, 0)), runs.get(c(0, 0)));
        assertEquals(List.of(c(1, 0), c(2, 0)), runs.get(c(1, 0)));
    }

    @Test
    void aRunIsWalkedFromItsLeastCellNorthEastSouthWest() {
        // A cross: walked from the west arm's end (the least cell), then round the middle north, east, south.
        sides.put(c(1, 1), NORTH | SOUTH | EAST | WEST);
        sides.put(c(1, 0), SOUTH);
        sides.put(c(1, 2), NORTH);
        sides.put(c(0, 1), EAST);
        sides.put(c(2, 1), WEST);
        Map<Long, List<Long>> runs = runs();
        assertEquals(Set.of(c(0, 1)), runs.keySet());
        assertEquals(List.of(c(0, 1), c(1, 1), c(1, 0), c(2, 1), c(1, 2)), runs.get(c(0, 1)));
    }

    @Test
    void aTroughHoldsUpToFullAndIsAsWideAsItsCells() {
        PipeGraph.Tank t = ChannelRuns.trough(Cells.pack(0, 64, 0), 4, Parcel.of("water", 500, 288.15), 1000, 50, 0.25, 1);
        assertEquals(64.4, t.floorY(), 1e-9);
        assertEquals(200, t.mass(), 1e-9); // 4 cells of 50 kg
        assertEquals(0.8, t.area(), 1e-9); // 200 kg standing 0.25 m deep
        assertEquals(288.15, t.kelvin(), 1e-9);
    }
}
