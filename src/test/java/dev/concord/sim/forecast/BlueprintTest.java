package dev.concord.sim.forecast;

import dev.concord.sim.Timetables;
import dev.concord.sim.econ.Probe;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlueprintTest {
    private static final Scenario TABLES = ForecastSamples.colony(0, 0, 0, 0, true);
    private static final String CARROT = ForecastSamples.CARROT, SEEDS = ForecastSamples.SEEDS;

    private static Blueprint blueprint(List<Blueprint.Group> people, Blueprint.Field field, Blueprint.Room room, Map<String, Object> overrides) {
        return new Blueprint("test", "tables.json", people, field == null ? List.of() : List.of(field), Map.of(CARROT, 40L), room, null, null,
                null, null, null, overrides);
    }

    private static Blueprint.Field field(int w, int d, Map<String, Integer> mix, String planting) {
        return new Blueprint.Field("field", w, d, mix, null, planting, null);
    }

    @Test
    void groupsBecomeVillagersOnTheirHours() {
        Scenario sc = blueprint(List.of(new Blueprint.Group("farmer", 2, 6, 14, null, 72000L, null),
                new Blueprint.Group("scholar", 1, 10, 22, null, null, null), new Blueprint.Group("idle", 3, null, null, null, null, null)),
                field(3, 3, Map.of(CARROT, 100), null), null, null).build(TABLES);
        Scenario.Settlement s = sc.colonies().get(0).settlements().get(0);
        assertEquals(6, s.villagers().size());
        Scenario.Villager farmer = s.villagers().get(0), scholar = s.villagers().get(2), idle = s.villagers().get(5);
        assertEquals("farmer", farmer.profession());
        assertEquals(8, farmer.farmHours(), 0);
        assertEquals("1000", farmer.hours().get(6));
        assertNull(farmer.hours().get(14));
        assertEquals(72000, farmer.workedFarm());
        assertEquals(Timetables.mask(10, 22) & TABLES.economy().studyWindow(), scholar.workMask());
        assertEquals(List.of("2000"), s.desks());
        assertEquals("2000", scholar.hours().get(12));
        assertEquals(0, idle.workMask());
        assertTrue(Collections.frequency(idle.hours(), null) == 24 && !idle.employed());
    }

    @Test
    void soilCountsTheFarmlandAround() {
        Scenario sc = blueprint(List.of(), field(3, 3, Map.of(CARROT, 100), null), null, null).build(TABLES);
        List<Scenario.Plot> plots = sc.colonies().get(0).settlements().get(0).farms().get(0).plots();
        assertEquals(9, plots.size());
        assertEquals(6.25f, plots.get(0).soil(), 0); // corner: itself wet (3) and 3 wet neighbours a quarter each
        assertEquals(7.75f, plots.get(1).soil(), 0); // edge
        assertEquals(10f, plots.get(4).soil(), 0); // middle
    }

    @Test
    void blocksAndRowsShareThePlotsByTheMix() {
        Map<String, Integer> mix = new LinkedHashMap<>();
        mix.put(CARROT, 50);
        mix.put(SEEDS, 50);
        List<Scenario.Plot> block = blueprint(List.of(), field(3, 3, mix, "block"), null, null).build(TABLES)
                .colonies().get(0).settlements().get(0).farms().get(0).plots();
        assertEquals(5, block.stream().filter(p -> p.crop().equals(CARROT)).count()); // the odd plot to the first in the mix
        assertEquals(CARROT, block.get(4).crop());
        assertEquals(SEEDS, block.get(5).crop());
        List<Scenario.Plot> rows = blueprint(List.of(), field(4, 2, mix, "rows"), null, null).build(TABLES)
                .colonies().get(0).settlements().get(0).farms().get(0).plots();
        assertEquals(List.of(CARROT, CARROT, SEEDS, SEEDS, CARROT, CARROT, SEEDS, SEEDS), rows.stream().map(Scenario.Plot::crop).toList());
    }

    @Test
    void leftoverPlotsGoOneEachToTheLargestShares() {
        Map<String, Scenario.Crop> crops = new LinkedHashMap<>(TABLES.crops());
        crops.put("minecraft:potato", TABLES.crops().get(CARROT));
        Scenario tables = new Scenario(TABLES.version(), TABLES.name(), TABLES.gameTime(), TABLES.dayTime(), TABLES.daylight(),
                TABLES.randomTickSpeed(), TABLES.economy(), TABLES.rules(), TABLES.mainCrops(), TABLES.items(), crops, TABLES.colonies());
        Map<String, Integer> mix = new LinkedHashMap<>();
        mix.put(CARROT, 1);
        mix.put(SEEDS, 1);
        mix.put("minecraft:potato", 1);
        List<Scenario.Plot> plots = blueprint(List.of(), field(11, 1, mix, "block"), null, null).build(tables)
                .colonies().get(0).settlements().get(0).farms().get(0).plots();
        assertEquals(List.of(4L, 4L, 3L), List.of(plots.stream().filter(p -> p.crop().equals(CARROT)).count(),
                plots.stream().filter(p -> p.crop().equals(SEEDS)).count(), plots.stream().filter(p -> p.crop().equals("minecraft:potato")).count()));
    }

    @Test
    void roomIsTheStocksChestsAndEmptyOnes() {
        Scenario.Store store = blueprint(List.of(), null, new Blueprint.Room(2), null).build(TABLES)
                .colonies().get(0).settlements().get(0).store();
        assertEquals(27 * 64 - 40, (long) store.spare().get(CARROT));
        assertEquals(2, store.free().size());
        assertEquals(27 * 64, (long) store.free().get(0).get(CARROT));
        assertNull(blueprint(List.of(), null, null, null).build(TABLES).colonies().get(0).settlements().get(0).store().spare());
    }

    @Test
    void overridesSetAnythingInTheScenario() {
        Scenario sc = blueprint(List.of(), null, null, Map.of("rules.tending", 3.0, "economy.mealPoints", 4L)).build(TABLES);
        assertEquals(3, sc.rules().tending(), 0);
        assertEquals(4, sc.economy().mealPoints(), 0);
    }

    @Test
    void unknownCropsAndRolesAreRefused() {
        assertThrows(IllegalArgumentException.class,
                () -> blueprint(List.of(), field(2, 2, Map.of("minecraft:melon_seeds", 100), null), null, null).build(TABLES));
        assertThrows(IllegalArgumentException.class,
                () -> blueprint(List.of(new Blueprint.Group("baker", 1, null, null, null, null, null)), null, null, null).build(TABLES));
    }

    @Test
    void aBlueprintStartsWithAWholeDay() {
        Scenario sc = blueprint(List.of(new Blueprint.Group("idle", 2, null, null, null, null, null)), null, null, null).build(TABLES);
        Output.Kept rows = new Output.Kept();
        new Run(sc, List.of(), 1, Probe.NONE, rows, 0).advance(2 * 24000L);
        assertEquals(List.of(0L, 1L), rows.settlements.stream().map(Rows.Settlement::day).toList());
        assertTrue(rows.settlements.get(0).servingsWanted() > 2.5, "a whole day's meals on day 0");
    }
}
