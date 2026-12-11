package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PipeFloodTest {
    private final Map<Long, PipeFlood.At> world = new HashMap<>();

    private static long c(int x, int y, int z) {
        return FlueGraph.pack(x, y, z);
    }

    private void pipes(int from, int to, int y) {
        for (int x = from; x <= to; x++) world.put(c(x, y, 0), PipeFlood.At.PIPE);
    }

    private PipeFlood.Found flood(long anchor, Set<Long> seen) {
        return PipeFlood.from(anchor, world::get, seen, 2048);
    }

    private PipeFlood.Found flood(long anchor) {
        return flood(anchor, new HashSet<>());
    }

    @Test
    void aRunOfPipeJoinsTheTanksAtItsEnds() {
        world.put(c(0, 0, 0), PipeFlood.At.tank("water"));
        pipes(1, 4, 0);
        world.put(c(5, 0, 0), PipeFlood.At.tank(""));
        PipeFlood.Found f = flood(c(0, 0, 0));
        assertEquals(Set.of(c(0, 0, 0), c(5, 0, 0)), f.tanks());
        assertEquals(4, f.pipes().size());
        assertEquals("water", f.fluid());
    }

    @Test
    void aTankOfAnotherFluidIsAShutEndAndItsOwnNetwork() {
        // Water tank, pipe, an oil tank in the way, pipe, another water tank: as the game floods them, anchor by anchor.
        world.put(c(0, 0, 0), PipeFlood.At.tank("water"));
        pipes(1, 2, 0);
        world.put(c(3, 0, 0), PipeFlood.At.tank("oil"));
        pipes(4, 5, 0);
        world.put(c(6, 0, 0), PipeFlood.At.tank("water"));
        Set<Long> seen = new HashSet<>();
        PipeFlood.Found water = flood(c(0, 0, 0), seen);
        assertEquals(Set.of(c(0, 0, 0)), water.tanks());
        assertEquals(Set.of(c(1, 0, 0), c(2, 0, 0)), water.pipes()); // nothing through the oil
        assertFalse(seen.contains(c(3, 0, 0)));
        assertEquals(java.util.Map.of(c(3, 0, 0), "oil"), water.refused()); // and it says what it wouldn't take
        // The oil tank's own turn: it takes the pipes nothing else has, and the water tank past them stays out.
        PipeFlood.Found oil = flood(c(3, 0, 0), seen);
        assertEquals("oil", oil.fluid());
        assertEquals(Set.of(c(3, 0, 0)), oil.tanks());
        assertEquals(Set.of(c(4, 0, 0), c(5, 0, 0)), oil.pipes());
        assertFalse(seen.contains(c(6, 0, 0)));
        PipeFlood.Found last = flood(c(6, 0, 0), seen);
        assertEquals(Set.of(c(6, 0, 0)), last.tanks());
        assertTrue(last.pipes().isEmpty());
    }

    @Test
    void whicheverAnchorGoesFirstNoCellIsInTwoNetworks() {
        world.put(c(0, 0, 0), PipeFlood.At.tank("water"));
        pipes(1, 2, 0);
        world.put(c(3, 0, 0), PipeFlood.At.tank("oil"));
        for (long[] order : new long[][]{{c(0, 0, 0), c(3, 0, 0)}, {c(3, 0, 0), c(0, 0, 0)}}) {
            Set<Long> seen = new HashSet<>(), taken = new HashSet<>();
            int cells = 0;
            for (long anchor : order) {
                if (seen.contains(anchor)) continue;
                PipeFlood.Found f = flood(anchor, seen);
                cells += f.size();
                taken.addAll(f.pipes());
                taken.addAll(f.tanks());
            }
            assertEquals(4, cells);
            assertEquals(4, taken.size());
        }
    }

    @Test
    void tanksJoinOnAnyFaceButNotATankOfAnotherFluid() {
        // Which of them are one vessel is Vessels' to say.
        world.put(c(0, 0, 0), PipeFlood.At.tank(""));
        world.put(c(0, 1, 0), PipeFlood.At.tank(""));
        world.put(c(1, 0, 0), PipeFlood.At.tank(""));
        world.put(c(0, 0, 1), PipeFlood.At.tank("water"));
        world.put(c(-1, 0, 0), PipeFlood.At.tank("oil"));
        PipeFlood.Found f = flood(c(0, 0, 0));
        assertEquals(Set.of(c(0, 0, 0), c(0, 1, 0), c(1, 0, 0), c(0, 0, 1)), f.tanks());
        assertEquals("water", f.fluid());
    }

    @Test
    void anIntakeJoinsOnlyPipes() {
        world.put(c(0, 0, 0), PipeFlood.At.INTAKE);
        world.put(c(1, 0, 0), PipeFlood.At.tank(""));
        world.put(c(0, 1, 0), PipeFlood.At.PIPE);
        PipeFlood.Found f = flood(c(0, 0, 0));
        assertTrue(f.tanks().isEmpty());
        assertEquals(Set.of(c(0, 1, 0)), f.pipes());
    }

    @Test
    void channelsRunSidewaysAndTakePipesOnAnyFace() {
        world.put(c(0, 0, 0), PipeFlood.At.CHANNEL);
        world.put(c(1, 0, 0), PipeFlood.At.CHANNEL);
        world.put(c(1, 1, 0), PipeFlood.At.CHANNEL); // one over another isn't the same run
        world.put(c(0, -1, 0), PipeFlood.At.PIPE);
        world.put(c(0, -2, 0), PipeFlood.At.tank(""));
        PipeFlood.Found f = flood(c(0, -2, 0));
        assertEquals(Set.of(c(0, 0, 0), c(1, 0, 0)), f.channels());
        assertEquals(Set.of(c(0, -1, 0)), f.pipes());
    }

    @Test
    void aPumpJoinsOnItsInletAndOutletOnly() {
        // Inlet west, outlet east; pipes on both, and one on top that it has no face for.
        world.put(c(0, 0, 0), PipeFlood.At.pump(new int[]{-1, 0, 0}, new int[]{1, 0, 0}));
        world.put(c(-1, 0, 0), PipeFlood.At.PIPE);
        world.put(c(1, 0, 0), PipeFlood.At.PIPE);
        world.put(c(0, 1, 0), PipeFlood.At.PIPE);
        PipeFlood.Found f = flood(c(0, 0, 0));
        assertEquals(Set.of(c(-1, 0, 0), c(1, 0, 0)), f.pipes());
        // And from the pipe on top, the pump isn't reached either.
        PipeFlood.Found top = flood(c(0, 1, 0));
        assertTrue(top.pumps().isEmpty());
        // A tank set straight against its outlet joins, with no pipe between.
        world.put(c(1, 0, 0), PipeFlood.At.tank(""));
        assertEquals(Set.of(c(1, 0, 0)), flood(c(0, 0, 0)).tanks());
        assertEquals(Set.of(c(0, 0, 0)), flood(c(1, 0, 0)).pumps());
    }

    @Test
    void aWellHeadJoinsAboveAndBelowOnly() {
        world.put(c(0, 0, 0), PipeFlood.At.WELL);
        world.put(c(0, -1, 0), PipeFlood.At.PIPE);
        world.put(c(0, -2, 0), PipeFlood.At.PIPE);
        world.put(c(1, 0, 0), PipeFlood.At.PIPE); // beside it: not joined
        world.put(c(0, 1, 0), PipeFlood.At.pump(new int[]{0, -1, 0}, new int[]{0, 1, 0})); // a pump sat on it
        world.put(c(0, 2, 0), PipeFlood.At.PIPE);
        PipeFlood.Found f = flood(c(0, 0, 0));
        assertEquals(Set.of(c(0, 0, 0)), f.wells());
        assertEquals(Set.of(c(0, -1, 0), c(0, -2, 0), c(0, 2, 0)), f.pipes());
        assertEquals(Set.of(c(0, 1, 0)), f.pumps());
        // A tank on a well head doesn't join it.
        world.put(c(0, 1, 0), PipeFlood.At.tank(""));
        assertTrue(flood(c(0, 0, 0)).tanks().isEmpty());
    }

    @Test
    void itStopsAtItsLimit() {
        world.put(c(0, 0, 0), PipeFlood.At.tank(""));
        pipes(1, 100, 0);
        PipeFlood.Found f = PipeFlood.from(c(0, 0, 0), world::get, new HashSet<>(), 10);
        assertEquals(10, f.pipes().size() + f.tanks().size());
    }

    // Sides as bits: down 1, up 2, north 4, south 8, west 16, east 32.

    @Test
    void twoPipesSideBySideJoinOnlyWhereBothAreOpenToEachOther() {
        // A tank, a pipe open west (to it) and east, and a second pipe beyond: shut toward the first, then open.
        world.put(c(0, 0, 0), PipeFlood.At.tank("water"));
        world.put(c(1, 0, 0), PipeFlood.At.pipe(16 | 32));
        world.put(c(2, 0, 0), PipeFlood.At.pipe(32));
        assertEquals(Set.of(c(1, 0, 0)), flood(c(0, 0, 0)).pipes());
        world.put(c(2, 0, 0), PipeFlood.At.pipe(16));
        assertEquals(Set.of(c(1, 0, 0), c(2, 0, 0)), flood(c(0, 0, 0)).pipes());
        // And the first shut toward the second: apart again.
        world.put(c(1, 0, 0), PipeFlood.At.pipe(16));
        assertEquals(Set.of(c(1, 0, 0)), flood(c(0, 0, 0)).pipes());
    }

    @Test
    void aPipeShutTowardATankDoesntJoinIt() {
        world.put(c(0, 0, 0), PipeFlood.At.tank("water"));
        world.put(c(1, 0, 0), PipeFlood.At.pipe(32));
        assertTrue(flood(c(0, 0, 0)).pipes().isEmpty());
    }

    @Test
    void channelsAreOneRunOnlyWhereOpenToEachOther() {
        // A pipe over a channel, and a channel beside that one: shut between them, then open.
        world.put(c(0, 1, 0), PipeFlood.At.tank("water"));
        world.put(c(1, 1, 0), PipeFlood.At.pipe(16 | 1));
        world.put(c(1, 0, 0), PipeFlood.At.channel(0));
        world.put(c(2, 0, 0), PipeFlood.At.channel(16));
        assertEquals(Set.of(c(1, 0, 0)), flood(c(0, 1, 0)).channels());
        world.put(c(1, 0, 0), PipeFlood.At.channel(32));
        assertEquals(Set.of(c(1, 0, 0), c(2, 0, 0)), flood(c(0, 1, 0)).channels());
    }

    @Test
    void aCreativeSourceJoinsATankOrAValveAgainstItButValvesDontJoinEachOther() {
        world.put(c(0, 0, 0), PipeFlood.At.source("water"));
        world.put(c(1, 0, 0), PipeFlood.At.tank(""));
        world.put(c(0, 1, 0), PipeFlood.At.feed("")); // a boiler's feed valve on top of it
        world.put(c(0, 2, 0), PipeFlood.At.feed("steam")); // its steam valve over that
        PipeFlood.Found f = flood(c(0, 0, 0));
        assertEquals(Set.of(c(1, 0, 0)), f.tanks());
        assertEquals(Set.of(c(0, 0, 0), c(0, 1, 0)), f.intakes());
        assertEquals("water", f.fluid());
    }
}
