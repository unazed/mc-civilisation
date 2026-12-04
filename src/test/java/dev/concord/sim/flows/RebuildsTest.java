package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Rebuilding only what a change touched has to come out as the level-wide rebuild would: the game
 * floods anchor by anchor in a fixed order, a later flood can't take what an earlier one did, and a
 * tank of another fluid is passed over and left to a flood of its own. So these change one cell of a
 * random world at a time, rebuild as Liquids and Flues do (Rebuilds.plan, then the anchors in its
 * stretch flooded in order), and check it against flooding the whole world again.
 */
class RebuildsTest {
    private static final int MAX = 1 << 20;

    private static long c(int x, int y, int z) {
        return Cells.pack(x, y, z);
    }

    /** A network as the game keeps it, for comparing: every cell its flood took, and its fluid. */
    private record Net(Set<Long> cells, String fluid) {
    }

    // ---- liquids ----

    private static boolean anchor(PipeFlood.At a) {
        return a != null && (a.kind() == PipeFlood.Kind.TANK || a.kind() == PipeFlood.Kind.INTAKE || a.kind() == PipeFlood.Kind.PUMP
                || a.kind() == PipeFlood.Kind.WELL);
    }

    /** The networks flooded from these anchors in order, as LiquidGraphs.build floods them. */
    private static List<Net> flood(Map<Long, PipeFlood.At> world, Iterable<Long> anchors, int max) {
        List<Net> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (long a : anchors) {
            if (seen.contains(a)) continue;
            PipeFlood.Found f = PipeFlood.from(a, world::get, seen, max);
            Set<Long> cells = new HashSet<>();
            cells.addAll(f.pipes());
            cells.addAll(f.tanks());
            cells.addAll(f.intakes());
            cells.addAll(f.channels());
            cells.addAll(f.pumps());
            cells.addAll(f.wells());
            out.add(new Net(cells, f.fluid()));
        }
        return out;
    }

    private static TreeSet<Long> anchors(Map<Long, PipeFlood.At> world) {
        TreeSet<Long> out = new TreeSet<>();
        world.forEach((k, v) -> {
            if (anchor(v)) out.add(k);
        });
        return out;
    }

    private static List<Net> all(Map<Long, PipeFlood.At> world, int max) {
        return flood(world, anchors(world), max);
    }

    /** What Liquids does on a change: Rebuilds' plan, the networks it takes out, the stretch flooded again from its anchors. */
    private static List<Net> changed(List<Net> before, Map<Long, PipeFlood.At> world, Set<Long> changed, Set<Net> asked, int max) {
        Map<Long, Net> byCell = new HashMap<>();
        for (Net n : before) for (long q : n.cells()) byCell.put(q, n);
        Rebuilds.Plan<Net> plan = Rebuilds.plan(changed, asked, byCell::get, Net::cells, seeds -> PipeFlood.reach(seeds, world::get, MAX), MAX);
        assertNotNull(plan);
        List<Long> from = new ArrayList<>();
        for (long a : anchors(world)) if (plan.reach().contains(a)) from.add(a);
        List<Net> out = new ArrayList<>(before);
        out.removeAll(plan.taken());
        out.addAll(flood(world, from, max));
        return out;
    }

    private static PipeFlood.At randomAt(Random r) {
        int[][] d = Cells.DIRS;
        return switch (r.nextInt(14)) {
            case 0, 1, 2, 3, 4, 5 -> PipeFlood.At.pipe(r.nextInt(64));
            case 6 -> PipeFlood.At.PIPE;
            case 7 -> PipeFlood.At.tank("water");
            case 8 -> PipeFlood.At.tank("oil");
            case 9 -> PipeFlood.At.tank("");
            case 10 -> PipeFlood.At.INTAKE;
            case 11 -> PipeFlood.At.channel(r.nextInt(64) & 0b111100);
            case 12 -> {
                int i = r.nextInt(6);
                yield PipeFlood.At.pump(d[i ^ 1], d[i]);
            }
            default -> PipeFlood.At.WELL;
        };
    }

    private static Map<Long, PipeFlood.At> randomWorld(Random r, int size, double fill) {
        Map<Long, PipeFlood.At> w = new HashMap<>();
        for (int x = 0; x < size; x++) for (int y = 0; y < 3; y++) for (int z = 0; z < size; z++) {
            if (r.nextDouble() < fill) w.put(c(x, y, z), randomAt(r));
        }
        return w;
    }

    @Test
    void onePlaceChangedAtATimeComesOutAsTheWholeLevelBuiltAgain() {
        Random r = new Random(7);
        for (int world = 0; world < 150; world++) {
            int max = world % 3 == 0 ? 6 : 2048; // now and then a flood cut short at its most cells too
            Map<Long, PipeFlood.At> w = randomWorld(r, 6, 0.3 + r.nextDouble() * 0.5);
            List<Net> nets = all(w, max);
            for (int edit = 0; edit < 25; edit++) {
                long at = c(r.nextInt(6), r.nextInt(3), r.nextInt(6));
                if (r.nextInt(3) == 0) w.remove(at);
                else w.put(at, randomAt(r));
                nets = changed(nets, w, Set.of(at), Set.of(), max);
                assertEquals(new HashSet<>(all(w, max)), new HashSet<>(nets), "world " + world + ", edit " + edit);
            }
        }
    }

    @Test
    void aNetworkThatAsksIsBuiltAgainWithWhatSharesItsStretch() {
        // Water tank, pipe, oil tank, pipe, water tank: three networks in one stretch. The middle one asking takes all three.
        Map<Long, PipeFlood.At> w = new HashMap<>();
        w.put(c(0, 0, 0), PipeFlood.At.tank("water"));
        w.put(c(1, 0, 0), PipeFlood.At.PIPE);
        w.put(c(2, 0, 0), PipeFlood.At.tank("oil"));
        w.put(c(3, 0, 0), PipeFlood.At.PIPE);
        w.put(c(4, 0, 0), PipeFlood.At.tank("water"));
        List<Net> nets = all(w, 2048);
        assertEquals(3, nets.size());
        Net oil = nets.stream().filter(n -> "oil".equals(n.fluid())).findFirst().orElseThrow();
        Map<Long, Net> byCell = new HashMap<>();
        for (Net n : nets) for (long q : n.cells()) byCell.put(q, n);
        Rebuilds.Plan<Net> plan = Rebuilds.plan(Set.of(), Set.of(oil), byCell::get, Net::cells, s -> PipeFlood.reach(s, w::get, MAX), MAX);
        assertEquals(new HashSet<>(nets), plan.taken());
        assertEquals(w.keySet(), plan.reach());
    }

    @Test
    void aPipeLaidBetweenTwoNetworksMakesOneAndTakenOutMakesTwoAgain() {
        Map<Long, PipeFlood.At> w = new HashMap<>();
        w.put(c(0, 0, 0), PipeFlood.At.tank("water"));
        w.put(c(1, 0, 0), PipeFlood.At.PIPE);
        w.put(c(3, 0, 0), PipeFlood.At.PIPE);
        w.put(c(4, 0, 0), PipeFlood.At.tank("water"));
        // And a third network well away, which nothing here should touch.
        w.put(c(0, 0, 5), PipeFlood.At.tank("water"));
        w.put(c(1, 0, 5), PipeFlood.At.PIPE);
        List<Net> nets = all(w, 2048);
        assertEquals(3, nets.size());
        Net away = nets.stream().filter(n -> n.cells().contains(c(0, 0, 5))).findFirst().orElseThrow();
        w.put(c(2, 0, 0), PipeFlood.At.PIPE);
        List<Net> joined = changed(nets, w, Set.of(c(2, 0, 0)), Set.of(), 2048);
        assertEquals(2, joined.size());
        assertTrue(joined.stream().anyMatch(n -> n.cells().size() == 5));
        assertTrue(joined.stream().anyMatch(n -> n == away), "the network away from it is left as it was");
        w.remove(c(2, 0, 0));
        List<Net> parted = changed(joined, w, Set.of(c(2, 0, 0)), Set.of(), 2048);
        assertEquals(new HashSet<>(nets), new HashSet<>(parted));
    }

    @Test
    void aStretchPastItsMostIsLeftToTheWholeLevel() {
        Map<Long, PipeFlood.At> w = new HashMap<>();
        for (int x = 0; x < 50; x++) w.put(c(x, 0, 0), PipeFlood.At.PIPE);
        assertNull(Rebuilds.plan(Set.of(c(0, 0, 0)), Set.<Net>of(), q -> null, Net::cells, s -> PipeFlood.reach(s, w::get, 20), 20));
    }

    // ---- flues ----

    private static List<Net> flues(Map<Long, FlueFlood.At> world, Iterable<Long> fireboxes) {
        List<Net> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (long f : fireboxes) {
            FlueFlood.Found found = FlueFlood.from(f, world::get, seen, 2048);
            if (found.flues().isEmpty()) continue;
            Set<Long> cells = new HashSet<>(found.flues());
            cells.addAll(found.fires().keySet());
            out.add(new Net(cells, "flue"));
        }
        return out;
    }

    private static List<Long> fireboxes(Map<Long, FlueFlood.At> world) {
        List<Long> out = new ArrayList<>();
        new TreeSet<>(world.keySet()).forEach(k -> {
            if (world.get(k).firebox()) out.add(k);
        });
        return out;
    }

    private static FlueFlood.At randomFlue(Random r, long at) {
        if (r.nextInt(5) == 0) return FlueFlood.At.firebox(Cells.side(at, 2 + r.nextInt(4)));
        return r.nextInt(8) == 0 ? FlueFlood.At.FLUE : FlueFlood.At.flue(r.nextInt(64));
    }

    @Test
    void fluesChangedOneAtATimeComeOutAsTheWholeLevelBuiltAgain() {
        Random r = new Random(11);
        for (int world = 0; world < 150; world++) {
            Map<Long, FlueFlood.At> w = new HashMap<>();
            for (int x = 0; x < 6; x++) for (int y = 0; y < 4; y++) for (int z = 0; z < 6; z++) {
                if (r.nextDouble() < 0.5) w.put(c(x, y, z), randomFlue(r, c(x, y, z)));
            }
            List<Net> nets = flues(w, fireboxes(w));
            for (int edit = 0; edit < 25; edit++) {
                long at = c(r.nextInt(6), r.nextInt(4), r.nextInt(6));
                if (r.nextInt(3) == 0) w.remove(at);
                else w.put(at, randomFlue(r, at));
                Map<Long, Net> byCell = new HashMap<>();
                for (Net n : nets) for (long q : n.cells()) byCell.put(q, n);
                Rebuilds.Plan<Net> plan = Rebuilds.plan(Set.of(at), Set.of(), byCell::get, Net::cells, s -> FlueFlood.reach(s, w::get, MAX), MAX);
                List<Long> from = new ArrayList<>();
                for (long f : fireboxes(w)) if (plan.reach().contains(f)) from.add(f);
                List<Net> next = new ArrayList<>(nets);
                next.removeAll(plan.taken());
                next.addAll(flues(w, from));
                nets = next;
                assertEquals(new HashSet<>(flues(w, fireboxes(w))), new HashSet<>(nets), "world " + world + ", edit " + edit);
            }
        }
    }

    @Test
    void aFlueReachesAFireboxAnywhereButItsMouth() {
        long box = c(0, 0, 0);
        Map<Long, FlueFlood.At> w = new HashMap<>();
        w.put(box, FlueFlood.At.firebox(c(0, 0, -1))); // its mouth north
        w.put(c(0, 0, -1), FlueFlood.At.FLUE);
        w.put(c(0, 1, 0), FlueFlood.At.flue(1)); // open down, onto it
        Set<Long> fromAbove = FlueFlood.reach(Set.of(c(0, 1, 0)), w::get, MAX);
        assertEquals(new LinkedHashSet<>(List.of(c(0, 1, 0), box)), fromAbove);
        assertEquals(Set.of(c(0, 0, -1)), FlueFlood.reach(Set.of(c(0, 0, -1)), w::get, MAX));
    }
}
