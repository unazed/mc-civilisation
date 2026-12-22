package dev.concord.sim;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.LongPredicate;

import static dev.concord.sim.ClaimGrowth.at;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClaimGrowthTest {
    private static final long HALL = at(0, 0);

    private static Set<Long> start() {
        Set<Long> s = new HashSet<>();
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) s.add(at(x, z));
        return s;
    }

    /** Grows a fresh claim by so many chunks, checking each is taken broadly; a map of it if "claims" is set. */
    private static Set<Long> grow(String what, int n, Set<Long> wanted, LongPredicate free, Map<Long, Double> rich) {
        Set<Long> claimed = start();
        Map<Long, Integer> when = new HashMap<>();
        for (int i = 1; i <= n; i++) {
            Long c = ClaimGrowth.next(claimed, HALL, wanted, free, rich);
            assertTrue(c != null && !claimed.contains(c) && free.test(c));
            assertTrue(ClaimGrowth.about(claimed, c) >= ClaimGrowth.BESIDE, "taken in a line");
            claimed.add(c);
            when.put(c, i);
        }
        if (System.getenv("CLAIMS_MAP") != null) {
            StringBuilder b = new StringBuilder("MAP " + what + "\n");
            for (int z = -6; z <= 6; z++) {
                b.append("MAP ");
                for (int x = -6; x <= 9; x++) {
                    long c = at(x, z);
                    String mark = wanted.contains(c) ? "*" : rich.containsKey(c) ? "$" : "";
                    b.append(String.format("%4s", c == HALL ? "H" : when.containsKey(c) ? when.get(c) + mark : claimed.contains(c) ? "#" : !free.test(c) ? "X" : mark.isEmpty() ? "." : mark));
                }
                b.append('\n');
            }
            System.out.print(b);
        }
        return claimed;
    }

    @Test
    void withNothingToHeadForItStaysRound() {
        Set<Long> c = grow("plain land", 16, Set.of(), x -> true, Map.of());
        for (long k : c) assertTrue(Math.max(Math.abs(ClaimGrowth.x(k)), Math.abs(ClaimGrowth.z(k))) <= 3);
    }

    @Test
    void itReachesRichLandBroadly() {
        assertTrue(grow("rich land 5 east", 16, Set.of(), x -> true, Map.of(at(5, 0), 1.0)).contains(at(5, 0)));
    }

    @Test
    void whatTheChiefWantsComesBeforeWhatsRich() {
        Set<Long> c = grow("wanted south, rich east", 16, Set.of(at(0, 5)), x -> true, Map.of(at(4, 0), 1.0));
        assertTrue(c.contains(at(0, 5)));
        assertTrue(grow("wanted south, rich east, longer", 26, Set.of(at(0, 5)), x -> true, Map.of(at(4, 0), 1.0)).contains(at(4, 0)));
    }

    @Test
    void itGoesRoundLandThatIsntFree() {
        LongPredicate free = c -> ClaimGrowth.x(c) != 2 || ClaimGrowth.z(c) > 1;
        grow("a neighbour in the way", 16, Set.of(), free, Map.of(at(4, 0), 1.0));
    }

    @Test
    void thePathToAWantedChunkIsTheWayItGrows() {
        Set<Long> wanted = Set.of(at(0, 5));
        var path = ClaimGrowth.path(start(), HALL, wanted, c -> true, Map.of(), wanted, 400);
        assertTrue(path.size() > 3 && path.get(path.size() - 1) == at(0, 5));
        assertTrue(ClaimGrowth.next(start(), HALL, wanted, c -> true, Map.of()).equals(path.get(0)));
        assertTrue(ClaimGrowth.path(start(), HALL, wanted, c -> true, Map.of(), wanted, path.size() - 1).isEmpty());
    }

    @Test
    void wantedChunksThatTouchAreOneGroup() {
        Set<Long> wanted = Set.of(at(0, 4), at(1, 5), at(2, 5), at(6, 5));
        Set<Long> group = ClaimGrowth.group(wanted, at(2, 5));
        assertTrue(group.equals(Set.of(at(0, 4), at(1, 5), at(2, 5))));
        var path = ClaimGrowth.path(start(), HALL, wanted, c -> true, Map.of(), group, 400);
        assertTrue(path.containsAll(group) && group.contains(path.get(path.size() - 1)));
    }

    @Test
    void hemmedInItStops() {
        Set<Long> all = start();
        assertNull(ClaimGrowth.next(all, HALL, Set.of(), c -> false, Map.of()));
    }
}
