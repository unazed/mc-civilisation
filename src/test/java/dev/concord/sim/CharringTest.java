package dev.concord.sim;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CharringTest {
    private static String k(int x, int y, int z) {
        return x + "," + y + "," + z;
    }

    /** A 3 × 3 × 2 stack of logs round the stake (the stake's own cell left out), on sealed ground. */
    private static Set<String> stack() {
        Set<String> logs = new HashSet<>();
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) for (int y = 0; y <= 1; y++) if (x != 0 || z != 0 || y != 0) logs.add(k(x, y, z));
        return logs;
    }

    /** Logs where given, the ground under y 0 sealed, earth over everything else unless open says otherwise. */
    private static Charring.World world(Set<String> logs, Set<String> open) {
        return (x, y, z) -> logs.contains(k(x, y, z)) ? Charring.Cell.LOG
                : open.contains(k(x, y, z)) ? Charring.Cell.OPEN : Charring.Cell.SEAL;
    }

    @Test
    void aCoveredStackIsSealedAndItsChargeIsEveryLogJoinedToTheStake() {
        Set<String> logs = stack();
        logs.add(k(3, 0, 0)); // not joined to the stack: not in the charge
        Charring.Scan s = Charring.scan(world(logs, Set.of()), Charring.Cell.LOG);
        assertEquals(17, s.charge().size());
        assertTrue(s.sealed());
    }

    @Test
    void aGapInTheEarthIsALeak() {
        Charring.Scan s = Charring.scan(world(stack(), Set.of(k(2, 1, 0))), Charring.Cell.LOG);
        assertFalse(s.sealed());
        assertEquals(1, s.leaks().size());
        assertEquals(2, s.leaks().get(0)[0]);
    }

    @Test
    void theFlueOverTheStakeIsItsVentNotALeak() {
        Set<String> logs = stack();
        logs.remove(k(0, 1, 0));
        Charring.Scan s = Charring.scan(world(logs, Set.of(k(0, 1, 0), k(0, 2, 0))), Charring.Cell.LOG);
        assertTrue(s.sealed());
        assertEquals(16, s.charge().size());
    }

    @Test
    void logsPastItsReachArentPartOfIt() {
        Set<String> logs = new HashSet<>();
        for (int x = 1; x <= 6; x++) logs.add(k(x, 0, 0));
        assertEquals(Charring.RADIUS, Charring.scan(world(logs, Set.of()), Charring.Cell.LOG).charge().size());
    }

    @Test
    void aCellItCantKnowGivesNoAnswer() {
        assertNull(Charring.scan((x, y, z) -> x > 0 ? null : Charring.Cell.LOG, Charring.Cell.LOG));
    }

    @Test
    void aBiggerChargeBurnsLongerUpToThreeDays() {
        assertEquals(2 * Charring.DAY, Charring.burnTicks(0));
        assertEquals(2.5 * Charring.DAY, Charring.burnTicks(64), 1);
        assertEquals(3 * Charring.DAY, Charring.burnTicks(1000));
    }

    @Test
    void aClampBurnsThenCoolsThenIsDone() {
        Charring.Clamp c = Charring.Clamp.NONE.light(1000, 64, java.util.List.of("minecraft:oak_log"));
        long burn = Charring.burnTicks(64);
        assertEquals(Charring.Phase.BURNING, c.phase(1000 + burn - 1));
        assertEquals(Charring.Phase.COOLING, c.phase(1000 + burn));
        assertEquals(Charring.Phase.DONE, c.phase(1000 + burn + Charring.COOL));
        assertEquals(Charring.Phase.UNLIT, c.charred().phase(1000 + burn + Charring.COOL));
    }

    @Test
    void aBurnStartedBeforeTimeZeroIsStillABurn() {
        Charring.Clamp c = new Charring.Clamp(java.util.List.of(), -60000, 0, 8, -1);
        assertEquals(Charring.Phase.DONE, c.phase(300));
    }

    @Test
    void goneOutItKeepsWhatItBurntWhenRelit() {
        Charring.Clamp c = Charring.Clamp.NONE.light(0, 64, java.util.List.of()).out(5000);
        assertEquals(Charring.Phase.OUT, c.phase(9000));
        Charring.Clamp again = c.light(20000, 64, java.util.List.of());
        assertEquals(5000, again.progress(20000));
    }

    @Test
    void aTickWatchedCoversTwoButNeverMoreThanHasPassed() {
        Charring.Clamp c = Charring.Clamp.NONE.light(0, 64, java.util.List.of());
        assertEquals(0.5, c.watch(1000, 250).tended(1000), 1e-9);
        assertEquals(1, c.watch(1000, 900).tended(1000), 1e-9);
    }

    @Test
    void theYieldIsSpreadEvenlyOverTheCharge() {
        int logs = 86, count = Charring.yield(logs, 1);
        assertEquals(43, count);
        int n = 0;
        for (int i = 0; i < logs; i++) if (Charring.yields(i, logs, count)) n++;
        assertEquals(count, n);
        assertTrue(Charring.yield(1, 0) >= 1);
    }

    @Test
    void tendedTwoLogsMakeACharcoalAndUntendedThree() {
        assertEquals(43, Charring.charcoal(86, 1), 1e-9);
        assertEquals(86 / 3.0, Charring.charcoal(86, 0), 1e-9);
        assertEquals(60 * (0.5 / 2 + 0.5 / 3), Charring.charcoal(60, 0.5), 1e-9);
    }
}
