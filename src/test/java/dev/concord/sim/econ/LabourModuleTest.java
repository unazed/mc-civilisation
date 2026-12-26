package dev.concord.sim.econ;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Labour and value-made edges the golden traces never reached. */
class LabourModuleTest {
    private static final UUID A = UUID.fromString(Samples.A), B = UUID.fromString(Samples.B);

    /** A colony's books with fixed labour values for anything villagers haven't made. */
    static final class Colony implements ColonyLabour {
        long day = 0;
        final Map<String, double[]> labour = new HashMap<>(), today = new HashMap<>();
        final Map<Long, Replay.Farm> farms = new LinkedHashMap<>();
        final Map<Long, Map<String, Double>> mix = new HashMap<>();
        final Map<String, Double> base = new HashMap<>();
        final java.util.Set<String> crops = new java.util.HashSet<>();
        final List<UUID> villagers = new ArrayList<>();
        final Map<UUID, Replay.Value> values = new HashMap<>();

        Replay.Farm farm(long pos, double ticks) {
            Replay.Farm f = new Replay.Farm(ticks);
            farms.put(pos, f);
            return f;
        }

        Replay.Value villager(UUID id) {
            villagers.add(id);
            return values.computeIfAbsent(id, k -> new Replay.Value(-1, 0, 0));
        }

        public long day() {
            return day;
        }

        public void setDay(long d) {
            day = d;
        }

        public Map<String, double[]> labour() {
            return labour;
        }

        public Map<String, double[]> today() {
            return today;
        }

        public Map<Long, Replay.Farm> farms() {
            return farms;
        }

        final Map<String, Map<String, Double>> inputs = new HashMap<>();
        final Map<Long, Waiting> waiting = new HashMap<>();

        public Map<String, Map<String, Double>> inputs() {
            return inputs;
        }

        public Map<Long, Waiting> waiting() {
            return waiting;
        }

        public boolean crop(String item) {
            return crops.contains(item);
        }

        public Map<String, Double> mixShares(long farm) {
            return mix.getOrDefault(farm, Map.of());
        }

        public double labourOf(String item) {
            double[] l = labour.get(item);
            return LabourModule.worked(l) ? l[0] / l[1] : base.getOrDefault(item, 0.0);
        }

        /** Items whose makers only added this much a unit (processed goods). */
        final Map<String, Double> added = new HashMap<>();

        public double addedOf(String item) {
            return added.containsKey(item) ? added.get(item) : labourOf(item);
        }

        public void labourChanged() {
        }

        public List<UUID> villagers() {
            return villagers;
        }

        public ValueState value(UUID id) {
            return values.computeIfAbsent(id, k -> new Replay.Value(-1, 0, 0));
        }
    }

    private static void close(Colony c) {
        LabourModule.close(c, c.day + 1, 0.3, Probe.NONE, 0, "colony");
    }

    @Test
    void theFirstCloseOnlyStartsTheBooks() {
        Colony c = new Colony();
        c.day = -1;
        c.today.put(LabourModule.RESEARCH, new double[]{1, 2});
        c.farm(1, 1000).crops.put("minecraft:wheat", new double[]{1, 4});
        Replay.Value a = c.villager(A);
        Replay.Capture cap = new Replay.Capture();
        LabourModule.close(c, 5, 0.3, cap, 0, "colony");
        assertEquals(5, c.day);
        assertTrue(c.today.isEmpty());
        assertTrue(c.farms.isEmpty());
        assertTrue(c.labour.isEmpty());
        assertEquals(-1, a.valueMade(), 0);
        assertTrue(((Trace.ColonyClose) cap.only()).first());
    }

    @Test
    void withoutAMixHoursGoByTheHarvests() {
        Colony c = new Colony();
        Replay.Farm f = c.farm(1, 1000);
        f.crops.put("minecraft:wheat", new double[]{1, 4});
        f.crops.put("minecraft:beetroot", new double[]{3, 2});
        close(c);
        assertArrayEquals(new double[]{0.25, 4}, c.labour.get("minecraft:wheat"), 0);
        assertArrayEquals(new double[]{0.75, 2}, c.labour.get("minecraft:beetroot"), 0);
    }

    @Test
    void aMixSplitsHoursEvenWithoutAHarvest() {
        Colony c = new Colony();
        c.farm(1, 2000);
        c.mix.put(1L, LabourModule.mixShares(Map.of("minecraft:carrot", 100), s -> s));
        close(c);
        assertArrayEquals(new double[]{2, 0}, c.labour.get("minecraft:carrot"), 0);
    }

    /** Eight hours a day, forty tomatoes every fifth: near enough an hour each all along, not four times that by the fourth day. */
    @Test
    void aCropsLabourHoldsBetweenHarvests() {
        Colony c = new Colony();
        c.crops.add("tomato");
        c.mix.put(1L, Map.of("tomato", 1.0));
        double least = 99, most = 0;
        for (int day = 1; day <= 60; day++) {
            Replay.Farm f = c.farm(1, 8000);
            if (day % 5 == 0) f.crops.put("tomato", new double[]{1, 40});
            close(c);
            if (day <= 40) continue;
            least = Math.min(least, c.labourOf("tomato"));
            most = Math.max(most, c.labourOf("tomato"));
        }
        assertTrue(least > 0.75 && most < 1.35, least + " to " + most);
    }

    @Test
    void hoursBookedToASeedGoToItsCrop() {
        Map<String, double[]> labour = new HashMap<>(Map.of("seeds", new double[]{3, 0}, "tomato", new double[]{1, 2},
                "carrot", new double[]{1, 5}, "made_seeds", new double[]{1, 4}));
        LabourModule.settleSeeds(labour, Map.of("seeds", "tomato", "carrot", "carrot", "made_seeds", "cabbage"));
        assertEquals(java.util.Set.of("tomato", "carrot", "made_seeds"), labour.keySet());
        assertArrayEquals(new double[]{4, 2}, labour.get("tomato"), 0);
        assertArrayEquals(new double[]{1, 5}, labour.get("carrot"), 0);
    }

    @Test
    void sharesWithNoWeightAddNoHours() {
        Colony c = new Colony();
        c.farm(1, 1000).crops.put("x", new double[]{0, 3});
        close(c);
        assertArrayEquals(new double[]{0, 3}, c.labour.get("x"), 0);
    }

    @Test
    void labourThatFadesOutDrops() {
        Colony c = new Colony();
        c.labour.put("a", new double[]{1e-4, 5});
        c.labour.put("b", new double[]{5e-5, 5e-5});
        close(c);
        assertTrue(c.labour.containsKey("a")); // hours under the line, units not
        assertFalse(c.labour.containsKey("b"));
    }

    @Test
    void workedNeedsUnitsAndHours() {
        assertFalse(LabourModule.worked(null));
        assertFalse(LabourModule.worked(new double[]{1, 1e-3}));
        assertTrue(LabourModule.worked(new double[]{1, 2e-3}));
        assertFalse(LabourModule.worked(new double[]{0, 1}));
    }

    @Test
    void aFarmWithNoWorkerWeightSharesNothing() {
        Colony c = new Colony();
        c.base.put("minecraft:wheat", 2.0);
        Replay.Farm f = c.farm(1, 1000);
        f.crops.put("minecraft:wheat", new double[]{1, 4});
        f.weight.put(A, 0.0);
        Replay.Value a = c.villager(A);
        close(c);
        assertEquals(0, a.valueMade(), 0);
    }

    @Test
    void valueFromSeveralFarmsAddsUpAndResearchCountsAtDeskHours() {
        Colony c = new Colony();
        c.base.put("minecraft:wheat", 1.5);
        for (long pos = 1; pos <= 2; pos++) {
            Replay.Farm f = c.farm(pos, 1000);
            f.crops.put("minecraft:wheat", new double[]{1, 2});
            f.weight.put(A, 1.0);
            f.weight.put(B, 3.0);
        }
        c.labour.put(LabourModule.RESEARCH, new double[]{2, 8}); // a quarter of an hour a point
        Replay.Value a = c.villager(A), b = c.villager(B);
        a.points = 2;
        // wheat is worked now: 2 h over 4 units, half an hour a unit, so each farm made 1 h
        close(c);
        assertEquals(2 * (1.0 / 4) + 2 * 0.25, a.valueMade(), 0);
        assertEquals(2 * (3.0 / 4), b.valueMade(), 0);
        assertEquals(0, a.valueToday(), 0);
        assertEquals(0, a.pointsToday(), 0);
    }

    @Test
    void valueMadeRollsOnOnceStarted() {
        Colony c = new Colony();
        Replay.Value a = c.villager(A);
        a.made = 10;
        close(c);
        assertEquals(7, a.valueMade(), 1e-12);
    }

    @Test
    void todayAndFarmsStartAfresh() {
        Colony c = new Colony();
        c.today.put(LabourModule.RESEARCH, new double[]{1, 2});
        c.farm(1, 1000).crops.put("minecraft:wheat", new double[]{1, 4});
        close(c);
        assertTrue(c.today.isEmpty());
        assertTrue(c.farms.isEmpty());
    }

    @Test
    void mixSharesWeighByLoadUnderTheItemGrown() {
        Map<String, Integer> mix = new LinkedHashMap<>();
        mix.put("minecraft:wheat_seeds", 50);
        mix.put("minecraft:carrot", 50);
        mix.put("minecraft:beetroot_seeds", 0);
        Map<String, Double> shares = LabourModule.mixShares(mix, s -> s.equals("minecraft:wheat_seeds") ? "minecraft:wheat" : s);
        assertEquals(List.of("minecraft:wheat", "minecraft:carrot"), new ArrayList<>(shares.keySet()));
        assertEquals(50, shares.get("minecraft:wheat"), 0);
        assertEquals(100, shares.get("minecraft:carrot"), 0);
    }

    @Test
    void aBakehousesWorkersAreCreditedWithTheWorkAdded() {
        Colony c = new Colony();
        UUID baker = UUID.randomUUID();
        c.villager(baker);
        Replay.Farm f = c.farm(7, 2000); // two hours at the bakehouse
        f.weight.put(baker, 2000.0);
        f.crops.put("flour", new double[]{20 * 30, 30}); // standard work as the load
        f.crops.put("bread", new double[]{50 * 4, 4});
        c.added.put("flour", 0.05);
        c.added.put("bread", 0.125);
        close(c);
        // hours split by the standard work: 600 to 200
        assertArrayEquals(new double[]{1.5, 30}, c.labour.get("flour"), 1e-9);
        assertArrayEquals(new double[]{0.5, 4}, c.labour.get("bread"), 1e-9);
        // and the baker's value is the work added, not the wheat's
        assertEquals(30 * 0.05 + 4 * 0.125, c.values.get(baker).made, 1e-9);
    }

    @Test
    void aPensDaysWithNothingMadeGoOnWhatItMakesNext() {
        Colony c = new Colony();
        for (int day = 0; day < 3; day++) {
            Replay.Farm f = c.farm(1, 1000);
            f.keeps = true;
            f.used.put("wheat", 4.0);
            if (day < 2) {
                close(c);
                assertTrue(c.labour.isEmpty());
                assertEquals(day + 1, c.waiting.get(1L).ticks() / 1000, 1e-9);
            }
        }
        c.farms.get(1L).crops.put("beef", new double[]{75, 3});
        c.farms.get(1L).crops.put("leather", new double[]{25, 1});
        close(c);
        assertTrue(c.waiting.isEmpty());
        assertEquals(3 * 0.75, c.labour.get("beef")[0], 1e-9);
        assertEquals(12 * 0.75, c.inputs.get("beef").get("wheat"), 1e-9);
        assertEquals(12 * 0.25, c.inputs.get("leather").get("wheat"), 1e-9);
    }

    @Test
    void whatsUsedRollsOnWithTheUnitsMade() {
        Colony c = new Colony();
        c.labour.put("steak", new double[]{1, 10}); // an old save's: nothing recorded
        for (int day = 0; day < 4; day++) {
            Replay.Farm f = c.farm(1, 1000);
            f.crops.put("steak", new double[]{1, 5 + day});
            f.inputs.put("steak", new HashMap<>(Map.of("beef", 5.0 + day)));
            close(c);
            assertEquals(1, c.inputs.get("steak").get("beef") / c.labour.get("steak")[1], 1e-9);
        }
        for (int day = 0; day < 60; day++) close(c);
        assertTrue(c.inputs.isEmpty());
    }
}
