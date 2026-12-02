package dev.concord.sim.logistics;

import dev.concord.sim.logistics.Distribution.Kind;
import dev.concord.sim.logistics.Distribution.Rule;
import dev.concord.sim.logistics.Distribution.Taker;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogisticsTest {
    private static final long LOTS = 1_000_000;

    private static Object[] boxed(long[] a) {
        Object[] out = new Object[a.length];
        for (int i = 0; i < a.length; i++) out[i] = a[i];
        return out;
    }

    private static void given(Distribution.Result r, long left, long... given) {
        assertArrayEquals(boxed(given), boxed(r.given()));
        assertEquals(left, r.left());
    }

    // ---- distribution ----

    @Test
    void theFarmKeepsItsSeedAndSendsTheRest() {
        Map<String, Taker> takers = Map.of("farm", new Taker(40, 64), "store", new Taker(LOTS, LOTS));
        List<Rule> rules = List.of(new Rule("farm", Kind.MAX, 0), new Rule("store", Kind.REST, 0));
        given(Distribution.allot(150, rules, takers::get, new Distribution.Tally()), 0, 40, 110);
        given(Distribution.allot(25, rules, takers::get, new Distribution.Tally()), 0, 25, 0);
    }

    @Test
    void roomLimitsEveryKindAndWhatNobodyTakesIsLeft() {
        Map<String, Taker> takers = Map.of("a", new Taker(100, 10), "b", new Taker(0, 5), "c", new Taker(50, 3));
        List<Rule> rules = List.of(new Rule("a", Kind.MAX, 0), new Rule("b", Kind.REST, 0), new Rule("c", Kind.AMOUNT, 20),
                new Rule("gone", Kind.REST, 0));
        given(Distribution.allot(40, rules, takers::get, new Distribution.Tally()), 22, 10, 5, 3, 0);
    }

    @Test
    void maxStopsAtWhatIsAskedFor() {
        Map<String, Taker> takers = Map.of("a", new Taker(0, 100), "b", new Taker(7, 100));
        given(Distribution.allot(30, List.of(new Rule("a", Kind.MAX, 0), new Rule("b", Kind.MAX, 0)), takers::get, new Distribution.Tally()), 23, 0, 7);
    }

    @Test
    void anAmountIsADaysLimit() {
        Map<String, Taker> takers = Map.of("kitchen", new Taker(0, LOTS), "store", new Taker(LOTS, LOTS));
        List<Rule> rules = List.of(new Rule("kitchen", Kind.AMOUNT, 16), new Rule("store", Kind.REST, 0));
        Distribution.Tally tally = new Distribution.Tally();
        given(Distribution.allot(10, rules, takers::get, tally), 0, 10, 0);
        given(Distribution.allot(10, rules, takers::get, tally), 0, 6, 4);
        given(Distribution.allot(10, rules, takers::get, tally), 0, 0, 10);
        assertEquals(16, tally.sent("kitchen"));
        tally.newDay();
        given(Distribution.allot(10, rules, takers::get, tally), 0, 10, 0);
    }

    @Test
    void aShareIsOfTheWholeBatchAndOwesItsFractions() {
        Map<String, Taker> takers = Map.of("ovens", new Taker(0, LOTS), "mill", new Taker(0, LOTS), "store", new Taker(LOTS, LOTS));
        List<Rule> rules = List.of(new Rule("ovens", Kind.SHARE, 0.5), new Rule("mill", Kind.SHARE, 0.25), new Rule("store", Kind.REST, 0));
        given(Distribution.allot(100, rules, takers::get, new Distribution.Tally()), 0, 50, 25, 25);
        Distribution.Tally tally = new Distribution.Tally();
        long ovens = 0, mill = 0, store = 0;
        for (int i = 0; i < 100; i++) {
            Distribution.Result r = Distribution.allot(1, rules, takers::get, tally);
            assertEquals(0, r.left());
            ovens += r.given()[0];
            mill += r.given()[1];
            store += r.given()[2];
        }
        // One at a time the shares hold over the run; the second in line waits its turn, so it trails by at most a unit.
        assertEquals(50, ovens);
        assertTrue(mill == 24 || mill == 25, "mill got " + mill);
        assertEquals(100, ovens + mill + store);
    }

    @Test
    void aFullDestinationsShareIsNotSavedUp() {
        Map<String, Taker> full = Map.of("ovens", new Taker(0, 0), "store", new Taker(LOTS, LOTS));
        Map<String, Taker> open = Map.of("ovens", new Taker(0, LOTS), "store", new Taker(LOTS, LOTS));
        List<Rule> rules = List.of(new Rule("ovens", Kind.SHARE, 0.5), new Rule("store", Kind.REST, 0));
        Distribution.Tally tally = new Distribution.Tally();
        for (int i = 0; i < 20; i++) given(Distribution.allot(10, rules, full::get, tally), 0, 0, 10);
        given(Distribution.allot(10, rules, open::get, tally), 0, 6, 4);
        given(Distribution.allot(10, rules, open::get, tally), 0, 5, 5);
    }

    @Test
    void aDestinationListedTwiceIsFilledOnce() {
        Map<String, Taker> takers = Map.of("a", new Taker(10, 12));
        List<Rule> rules = List.of(new Rule("a", Kind.MAX, 0), new Rule("a", Kind.REST, 0), new Rule("a", Kind.MAX, 0));
        given(Distribution.allot(50, rules, takers::get, new Distribution.Tally()), 38, 10, 2, 0);
        Map<String, Taker> roomy = Map.of("a", new Taker(10, 100));
        given(Distribution.allot(50, List.of(new Rule("a", Kind.MAX, 0), new Rule("a", Kind.MAX, 0)), roomy::get, new Distribution.Tally()), 40, 10, 0);
    }

    @Test
    void oddNumbersGiveNothing() {
        Map<String, Taker> takers = Map.of("a", new Taker(-5, 100), "b", new Taker(100, -5), "c", new Taker(100, 100));
        List<Rule> rules = List.of(new Rule("a", Kind.MAX, 0), new Rule("b", Kind.REST, 0), new Rule("c", Kind.AMOUNT, Double.NaN),
                new Rule("c", Kind.SHARE, Double.NaN), new Rule("c", Kind.SHARE, 7));
        given(Distribution.allot(10, rules, takers::get, new Distribution.Tally()), 0, 0, 0, 0, 0, 10);
        given(Distribution.allot(-3, rules, takers::get, new Distribution.Tally()), 0, 0, 0, 0, 0, 0);
    }

    // ---- haul plans ----

    private static Distribution.Plan plan(Map<String, Long> load, Map<String, List<Rule>> rules, Map<String, Taker> takers) {
        return Distribution.plan(load, rules::get, (to, good) -> takers.get(to + "/" + good), g -> new Distribution.Tally(), "farm");
    }

    private static Map<String, Long> load(Object... pairs) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) out.put((String) pairs[i], ((Number) pairs[i + 1]).longValue());
        return out;
    }

    @Test
    void aHaulKeepsTheFarmsSeedAndDropsTheRestAtOneStop() {
        List<Rule> rules = List.of(new Rule("farm", Kind.MAX, 0), new Rule("store", Kind.REST, 0));
        Distribution.Plan p = plan(load("potato", 30, "wheat", 12), Map.of("potato", rules, "wheat", rules),
                Map.of("farm/potato", new Taker(4, 4), "farm/wheat", new Taker(0, 0),
                        "store/potato", new Taker(LOTS, LOTS), "store/wheat", new Taker(LOTS, LOTS)));
        assertEquals(List.of(new Distribution.Stop("store", load("potato", 26, "wheat", 12))), p.stops());
        assertEquals(load("potato", 4), p.kept());
        assertTrue(p.left().isEmpty());
    }

    @Test
    void aFullStoreSpillsIntoTheNextStopAndTheLastSpillIsLeft() {
        List<Rule> rules = List.of(new Rule("near", Kind.REST, 0), new Rule("far", Kind.REST, 0));
        Distribution.Plan p = plan(load("wheat", 20, "seeds", 9), Map.of("wheat", rules, "seeds", rules),
                Map.of("near/wheat", new Taker(8, 8), "far/wheat", new Taker(5, 5),
                        "near/seeds", new Taker(0, 0), "far/seeds", new Taker(LOTS, LOTS)));
        assertEquals(List.of(new Distribution.Stop("near", load("wheat", 8)), new Distribution.Stop("far", load("wheat", 5, "seeds", 9))),
                p.stops());
        assertEquals(load("wheat", 7), p.left());
        assertTrue(p.kept().isEmpty());
    }

    @Test
    void aGoodWithNoRulesOrNoRoomAnywhereMakesNoStops() {
        List<Rule> rules = List.of(new Rule("store", Kind.REST, 0));
        Map<String, List<Rule>> byGood = new LinkedHashMap<>();
        byGood.put("wheat", rules);
        Distribution.Plan p = plan(load("wheat", 6, "stick", 2), byGood, Map.of("store/wheat", new Taker(0, 0)));
        assertTrue(p.stops().isEmpty());
        assertEquals(load("wheat", 6, "stick", 2), p.left());
    }

    @Test
    void eachGoodHasItsOwnTally() {
        Map<String, Distribution.Tally> tallies = new LinkedHashMap<>();
        List<Rule> rules = List.of(new Rule("kitchen", Kind.AMOUNT, 5), new Rule("store", Kind.REST, 0));
        for (int day = 0; day < 2; day++) {
            Distribution.Plan p = Distribution.plan(load("wheat", 4, "carrot", 4), g -> rules, (to, g) -> new Taker(LOTS, LOTS),
                    g -> tallies.computeIfAbsent(g, k -> new Distribution.Tally()), "farm");
            long kitchen = p.stops().get(0).goods().get("wheat"), carrots = p.stops().get(0).goods().get("carrot");
            assertEquals("kitchen", p.stops().get(0).to());
            assertEquals(day == 0 ? 4L : 1L, kitchen);
            assertEquals(day == 0 ? 4L : 1L, carrots);
        }
    }

    // ---- tallies and rule edits ----

    @Test
    void aPlanOnACopyLeavesTheDaysCountAloneUntilItIsSent() {
        Distribution.Tally real = new Distribution.Tally();
        List<Rule> rules = List.of(new Rule("kitchen", Kind.AMOUNT, 5), new Rule("store", Kind.REST, 0));
        Map<String, Taker> takers = Map.of("kitchen", new Taker(LOTS, LOTS), "store", new Taker(LOTS, LOTS));
        for (int i = 0; i < 2; i++) {
            Distribution.Tally scratch = real.copy();
            given(Distribution.allot(4, rules, takers::get, scratch), 0, 4, 0);
            assertEquals(4, scratch.sent("kitchen"));
            assertEquals(0, real.sent("kitchen"));
        }
        real.add("kitchen", 4);
        given(Distribution.allot(4, rules, takers::get, real.copy()), 0, 1, 3);
        Distribution.Tally saved = new Distribution.Tally(real.sentToday(), real.owed());
        assertEquals(4, saved.sent("kitchen"));
    }

    @Test
    void whatASharesPlanLeftOwedIsKept() {
        Distribution.Tally real = new Distribution.Tally();
        List<Rule> rules = List.of(new Rule("mill", Kind.SHARE, 0.5), new Rule("store", Kind.REST, 0));
        Map<String, Taker> takers = Map.of("mill", new Taker(LOTS, LOTS), "store", new Taker(LOTS, LOTS));
        Distribution.Tally scratch = real.copy();
        given(Distribution.allot(1, rules, takers::get, scratch), 0, 0, 1);
        real.keepOwed(scratch);
        assertEquals(0.5, real.owed().get("mill"), 1e-9);
        given(Distribution.allot(1, rules, takers::get, real.copy()), 0, 1, 0);
    }

    private static final List<Rule> LIST = List.of(new Rule("self", Kind.MAX, 0), new Rule("a", Kind.AMOUNT, 16), new Rule("b", Kind.REST, 0));

    @Test
    void rulesMoveUpAndDownButNotOffTheEnds() {
        assertEquals(List.of(LIST.get(1), LIST.get(0), LIST.get(2)), Rules.move(LIST, 1, -1));
        assertEquals(List.of(LIST.get(0), LIST.get(2), LIST.get(1)), Rules.move(LIST, 1, 1));
        assertEquals(LIST, Rules.move(LIST, 0, -1));
        assertEquals(LIST, Rules.move(LIST, 2, 1));
        assertEquals(LIST, Rules.move(LIST, 1, 2));
        assertEquals(LIST, Rules.move(LIST, 0, 2));
        assertEquals(LIST, Rules.move(LIST, 3, -1));
    }

    @Test
    void aDestinationIsInAListOnce() {
        assertEquals(LIST, Rules.add(LIST, "a"));
        assertEquals(new Rule("c", Kind.REST, 0), Rules.add(LIST, "c").get(3));
        assertEquals(LIST, Rules.retarget(LIST, 1, "b"));
        assertEquals(new Rule("c", Kind.AMOUNT, 16), Rules.retarget(LIST, 1, "c").get(1));
        assertEquals(LIST, Rules.retarget(LIST, 5, "c"));
        assertEquals(List.of(LIST.get(0), LIST.get(2)), Rules.remove(LIST, 1));
        assertEquals(LIST, Rules.remove(LIST, -1));
        assertEquals(List.of(LIST.get(0), LIST.get(1)), Rules.strip(LIST, "b"));
        assertEquals(LIST, Rules.strip(LIST, "c"));
        assertEquals(List.of(LIST.get(0), LIST.get(2)), Rules.keep(LIST, Set.of("self", "b", "z")));
        assertTrue(Rules.keep(LIST, Set.of("self", "a", "b")) == LIST);
    }

    @Test
    void kindsStartAtTheirOwnValuesAndValuesStayInRange() {
        assertEquals(new Rule("b", Kind.SHARE, 0.5), Rules.kind(LIST, 2, Kind.SHARE).get(2));
        assertEquals(new Rule("b", Kind.AMOUNT, 16), Rules.kind(LIST, 2, Kind.AMOUNT).get(2));
        assertEquals(new Rule("a", Kind.MAX, 0), Rules.kind(LIST, 1, Kind.MAX).get(1));
        assertEquals(LIST, Rules.kind(LIST, 1, Kind.AMOUNT));
        List<Rule> forty = Rules.value(LIST, 1, 40);
        assertEquals(forty, Rules.kind(forty, 1, Kind.AMOUNT));
        assertEquals(new Rule("a", Kind.AMOUNT, 1200), Rules.value(LIST, 1, 1200.7).get(1));
        assertEquals(new Rule("a", Kind.AMOUNT, 0), Rules.value(LIST, 1, -3).get(1));
        assertEquals(LIST, Rules.value(LIST, 1, Double.NaN));
        assertEquals(LIST, Rules.value(LIST, 2, 9));
        List<Rule> share = Rules.kind(LIST, 2, Kind.SHARE);
        assertEquals(new Rule("b", Kind.SHARE, 1), Rules.value(share, 2, 1.5).get(2));
        assertEquals(new Rule("b", Kind.SHARE, 0.25), Rules.value(share, 2, 0.25).get(2));
    }

    @Test
    void aListLeavesSurplusUnlessSomewhereElseTakesTheRest() {
        assertTrue(!Rules.leaves(LIST, "self"));
        assertTrue(Rules.leaves(Rules.remove(LIST, 2), "self"));
        assertTrue(Rules.leaves(List.of(new Rule("self", Kind.REST, 0)), "self"));
        assertTrue(!Rules.leaves(List.of(new Rule("a", Kind.MAX, 0)), "self"));
        assertTrue(Rules.leaves(List.of(), "self"));
    }

    // ---- layout ----

    private static Layout.Site site(String id, int x, int z) {
        return new Layout.Site(id, x, z);
    }

    @Test
    void sitesSnapAndEmptyRowsAndColumnsGo() {
        Map<String, Layout.Cell> c = Layout.place(List.of(site("hall", 0, 0), site("farm", 100, 3), site("store", 4, 90), site("far", -300, -300)), 16);
        assertEquals(new Layout.Cell(1, 1), c.get("hall"));
        assertEquals(new Layout.Cell(2, 1), c.get("farm"));
        assertEquals(new Layout.Cell(1, 2), c.get("store"));
        assertEquals(new Layout.Cell(0, 0), c.get("far"));
        assertEquals(List.of("hall", "farm", "store", "far"), List.copyOf(c.keySet()));
    }

    @Test
    void aRoomsSitesStackInOneColumnInTheirOrder() {
        List<Layout.Site> sites = List.of(site("hall", 0, 0), site("bake", 40, 2), site("store", 44, 30), site("farm", 41, 16));
        Map<String, Layout.Cell> c = Layout.place(sites, List.of(List.of("bake", "store")), 16);
        assertEquals(c.get("bake").col(), c.get("store").col());
        assertEquals(c.get("bake").row() + 1, c.get("store").row());
        assertTrue(!c.get("farm").equals(c.get("store")) && !c.get("farm").equals(c.get("bake")));
        assertEquals(c, Layout.place(sites.reversed(), List.of(List.of("bake", "store")), 16).entrySet().stream()
                .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
    }

    @Test
    void noTwoShareACellAndTheNearestKeepsIt() {
        List<Layout.Site> sites = new ArrayList<>();
        sites.add(site("b", 3, 2));
        sites.add(site("a", 1, 0));
        sites.add(site("c", -2, 1));
        sites.add(site("d", 5, 5));
        Map<String, Layout.Cell> c = Layout.place(sites, 16);
        assertEquals(4, new HashSet<>(c.values()).size());
        // a is nearest the middle of the cell they all round to; b is east of it, c west, d south-east.
        assertTrue(c.get("b").col() > c.get("a").col());
        assertTrue(c.get("c").col() < c.get("a").col());
        assertTrue(c.get("d").row() > c.get("a").row());
        List<Layout.Site> shuffled = List.of(sites.get(3), sites.get(1), sites.get(0), sites.get(2));
        assertEquals(c, new LinkedHashMap<>(Layout.place(shuffled, 16)));
    }

    @Test
    void aNewSiteLeavesTheOthersInOrder() {
        List<Layout.Site> sites = new ArrayList<>(List.of(site("hall", 0, 0), site("farm", 40, 0), site("store", 0, 40)));
        Map<String, Layout.Cell> before = Layout.place(sites, 16);
        sites.add(site("mill", 20, 20));
        Map<String, Layout.Cell> after = Layout.place(sites, 16);
        assertTrue(after.get("hall").col() < after.get("mill").col() && after.get("mill").col() < after.get("farm").col());
        assertTrue(after.get("hall").row() < after.get("mill").row() && after.get("mill").row() < after.get("store").row());
        assertEquals(after.get("hall").row(), after.get("farm").row());
        assertEquals(before.get("hall"), new Layout.Cell(0, 0));
        assertEquals(0, Layout.place(List.of(), 16).size());
    }

    @Test
    void positionsRoundToTheNearestCell() {
        // 12 is nearer the cell at 16 than the one at 0, so it's the two on the right that share a cell, and all three stay in a row.
        Map<String, Layout.Cell> c = Layout.place(List.of(site("r", 0, 0), site("p", 12, 0), site("q", 20, 0)), 16);
        assertEquals(new Layout.Cell(0, 0), c.get("r"));
        assertEquals(new Layout.Cell(1, 0), c.get("p"));
        assertEquals(new Layout.Cell(2, 0), c.get("q"));
    }

    // ---- routes ----

    private static Map<String, Layout.Cell> cells(Object... idColRow) {
        Map<String, Layout.Cell> out = new LinkedHashMap<>();
        for (int i = 0; i < idColRow.length; i += 3) out.put((String) idColRow[i], new Layout.Cell((Integer) idColRow[i + 1], (Integer) idColRow[i + 2]));
        return out;
    }

    private static Routes.Route one(Map<String, Layout.Cell> cells, String from, String to) {
        return Routes.route(cells, List.of(new Routes.Link(from, to))).get(0);
    }

    private static void corners(Routes.Route r, int... xy) {
        int[] xs = new int[xy.length / 2], ys = new int[xy.length / 2];
        for (int i = 0; i < xs.length; i++) {
            xs[i] = xy[2 * i];
            ys[i] = xy[2 * i + 1];
        }
        assertEquals(java.util.Arrays.toString(xs) + java.util.Arrays.toString(ys), java.util.Arrays.toString(r.xs()) + java.util.Arrays.toString(r.ys()));
    }

    /** No stretch of a route may cross a structure other than its two ends. */
    private static void clear(Map<String, Layout.Cell> cells, Routes.Route r, String from, String to) {
        Set<String> hit = new HashSet<>();
        for (int i = 0; i + 1 < r.xs().length; i++) {
            assertTrue(r.xs()[i] == r.xs()[i + 1] || r.ys()[i] == r.ys()[i + 1], "a stretch isn't straight");
            for (Map.Entry<String, Layout.Cell> e : cells.entrySet()) {
                int cx = 2 * e.getValue().col() + 1, cy = 2 * e.getValue().row() + 1;
                boolean onX = cx >= Math.min(r.xs()[i], r.xs()[i + 1]) && cx <= Math.max(r.xs()[i], r.xs()[i + 1]);
                boolean onY = cy >= Math.min(r.ys()[i], r.ys()[i + 1]) && cy <= Math.max(r.ys()[i], r.ys()[i + 1]);
                if (onX && onY) hit.add(e.getKey());
            }
        }
        assertEquals(Set.of(from, to), hit);
    }

    @Test
    void neighboursJoinStraight() {
        Map<String, Layout.Cell> c = cells("a", 0, 0, "b", 2, 0, "d", 0, 3);
        corners(one(c, "a", "b"), 1, 1, 5, 1);
        corners(one(c, "d", "a"), 1, 7, 1, 1);
    }

    @Test
    void aBlockedRowOrColumnGoesRoundByTheStreet() {
        Map<String, Layout.Cell> c = cells("a", 0, 1, "mid", 1, 1, "b", 2, 1, "under", 0, 2, "low", 0, 3);
        Routes.Route row = one(c, "a", "b");
        corners(row, 1, 3, 1, 2, 5, 2, 5, 3);
        clear(c, row, "a", "b");
        Routes.Route col = one(c, "a", "low");
        corners(col, 1, 3, 2, 3, 2, 7, 1, 7);
        clear(c, col, "a", "low");
    }

    @Test
    void oneCornerThroughEmptyCellsElseTheStreets() {
        Map<String, Layout.Cell> open = cells("a", 0, 0, "b", 2, 2);
        corners(one(open, "a", "b"), 1, 1, 5, 1, 5, 5);
        Map<String, Layout.Cell> firstTaken = cells("a", 0, 0, "b", 2, 2, "x", 2, 0);
        corners(one(firstTaken, "a", "b"), 1, 1, 1, 5, 5, 5);
        Map<String, Layout.Cell> bothTaken = cells("a", 0, 0, "b", 2, 2, "x", 2, 0, "y", 0, 2);
        Routes.Route r = one(bothTaken, "a", "b");
        corners(r, 1, 1, 2, 1, 2, 4, 5, 4, 5, 5);
        clear(bothTaken, r, "a", "b");
        Routes.Route back = one(bothTaken, "b", "a");
        corners(back, 5, 5, 4, 5, 4, 2, 1, 2, 1, 1);
        clear(bothTaken, back, "b", "a");
    }

    @Test
    void linesOnTheSameStretchTakeLanes() {
        Map<String, Layout.Cell> c = cells("farm", 0, 0, "store", 1, 0, "hall", 1, 1);
        List<Routes.Route> r = Routes.route(c, List.of(new Routes.Link("farm", "store"), new Routes.Link("store", "farm"),
                new Routes.Link("farm", "store"), new Routes.Link("store", "hall"), new Routes.Link("nowhere", "hall"), new Routes.Link("hall", "hall")));
        assertEquals(0, r.get(0).lanes()[0]);
        assertEquals(1, r.get(1).lanes()[0]);
        assertEquals(-1, r.get(2).lanes()[0]);
        assertEquals(0, r.get(3).lanes()[0]);
        assertNull(r.get(4));
        assertNull(r.get(5));
        Map<String, Layout.Cell> row = cells("a", 0, 0, "b", 1, 0, "c", 2, 0);
        List<Routes.Route> endToEnd = Routes.route(row, List.of(new Routes.Link("a", "b"), new Routes.Link("b", "c")));
        assertEquals(0, endToEnd.get(1).lanes()[0]);
    }
}
