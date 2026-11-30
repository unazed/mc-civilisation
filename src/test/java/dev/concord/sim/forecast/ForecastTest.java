package dev.concord.sim.forecast;

import dev.concord.sim.econ.Json;
import dev.concord.sim.econ.PayModule;
import dev.concord.sim.econ.Probe;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ForecastTest {
    private static final String CARROT = ForecastSamples.CARROT;

    private static Output.Kept run(Scenario sc, List<Event> events, int days, int runs, long seed) {
        return Forecast.run(sc, events, new Forecast.Options(days, runs, seed), Probe.NONE);
    }

    private static Event event(double day, String kind, String target, String item, double amount) {
        return new Event(day, kind, "", target, item, amount, 0, null);
    }

    private static List<Rows.Settlement> days(Output.Kept k, int run) {
        return k.settlements.stream().filter(r -> r.run() == run).toList();
    }

    @Test
    void theSameSeedGivesTheSameForecast() {
        Scenario sc = ForecastSamples.colony(2, 2, 8, 64);
        Output.Kept a = run(sc, List.of(), 5, 3, 42), b = run(sc, List.of(), 5, 3, 42), c = run(sc, List.of(), 5, 3, 43);
        assertEquals(Json.write(a.market), Json.write(b.market));
        assertEquals(Json.write(a.villagers), Json.write(b.villagers));
        assertFalse(Json.write(a.market).equals(Json.write(c.market)));
    }

    @Test
    void aDayAFullDayEach() {
        Output.Kept k = run(ForecastSamples.colony(2, 2, 8, 64), List.of(), 5, 1, 1);
        List<Rows.Settlement> d = days(k, 0);
        assertEquals(5, d.size()); // days 0 (the rest of the first) to 4
        for (int i = 0; i < d.size(); i++) assertEquals(i, d.get(i).day());
        assertEquals(4 * 5, k.villagers.size());
        assertTrue(k.colonies.size() >= 4);
    }

    @Test
    void aWellStaffedFarmFeedsEveryone() {
        Output.Kept k = run(ForecastSamples.colony(2, 2, 8, 64), List.of(), 10, 2, 1);
        for (Rows.Settlement r : k.settlements) {
            assertEquals(r.servingsWanted(), r.servingsGiven(), 1e-9);
            if (r.day() > 0) assertTrue(r.harvests() > 0);
        }
        for (Rows.Villager v : k.villagers) {
            assertEquals(1, v.fed(), 1e-9);
            if (v.day() > 0) assertEquals(1.1, v.productivity(), 1e-9); // content: fed, housed, decently paid
        }
    }

    @Test
    void farmWorkMakesFarmersHungrier() {
        // 8 h farming (1/8 a meal an hour) and 16 h free (1/16): 2 meals a day each; idle all day: 1.5
        Output.Kept farmers = run(ForecastSamples.colony(2, 0, 8, 640), List.of(), 6, 1, 1);
        Output.Kept idle = run(ForecastSamples.colony(0, 2, 0, 640), List.of(), 6, 1, 1);
        double f = 0, i = 0;
        for (Rows.Settlement r : farmers.settlements) if (r.day() > 0) f += r.servingsWanted();
        for (Rows.Settlement r : idle.settlements) if (r.day() > 0) i += r.servingsWanted();
        assertTrue(f > i * 1.15, f + " vs " + i);
    }

    @Test
    void withNoFoodTheyGoHungryAndLoyaltyFalls() {
        Output.Kept k = run(ForecastSamples.colony(0, 3, 0, 0), List.of(), 6, 1, 1);
        Rows.Settlement last = days(k, 0).get(days(k, 0).size() - 1);
        assertEquals(0, last.servingsGiven(), 0);
        assertTrue(last.servingsWanted() > 0);
        Rows.Villager v = k.villagers.get(k.villagers.size() - 1);
        assertEquals(0, v.fed(), 1e-9);
        assertTrue(v.loyalty() < 60, "loyalty " + v.loyalty());
        assertTrue(v.hunger() > 0);
    }

    @Test
    void stockArrivesWhenAnEventSaysSo() {
        Output.Kept hungry = run(ForecastSamples.colony(0, 3, 0, 0), List.of(event(1, "stock", null, CARROT, 500)), 4, 1, 1);
        List<Rows.Settlement> d = days(hungry, 0);
        assertEquals(0, d.get(0).servingsGiven(), 0);
        Rows.Settlement after = d.get(d.size() - 1);
        assertEquals(after.servingsWanted(), after.servingsGiven(), 1e-9);
    }

    @Test
    void villagersLeaveAndJoin() {
        Scenario sc = ForecastSamples.colony(2, 2, 8, 64);
        Output.Kept k = run(sc, List.of(event(1.5, "leave", "Idler 3", null, 0),
                new Event(2.5, "join", "", "Farmer 1", null, 0, 0, "Newcomer")), 5, 1, 1);
        List<Rows.Settlement> d = days(k, 0);
        assertEquals(4, d.get(0).villagers());
        assertEquals(5 - 1, d.get(d.size() - 1).villagers()); // one left, one came
        assertTrue(k.villagers.stream().anyMatch(v -> v.name().equals("Newcomer")));
        assertTrue(k.villagers.stream().filter(v -> v.day() >= 3).noneMatch(v -> v.name().equals("Idler 3")));
    }

    @Test
    void aBlightStopsTheHarvest() {
        Scenario sc = ForecastSamples.colony(2, 0, 8, 640);
        Output.Kept k = run(sc, List.of(new Event(0.01, "growth", "", "*", null, 0, 30, null)), 8, 1, 1);
        List<Rows.Settlement> d = days(k, 0);
        assertEquals(0, d.get(d.size() - 1).harvests()); // whatever was ripe is in; nothing more ripens
    }

    @Test
    void aWageBasketIsPaidFromStock() {
        Output.Kept k = run(ForecastSamples.colony(2, 0, 8, 64), List.of(event(0.5, "wage", "farmer", CARROT, 2)), 3, 1, 1);
        Rows.Villager last = k.villagers.get(k.villagers.size() - 1);
        assertTrue(last.basket() > 0);
    }

    @Test
    void fullStockpilesOnlyTakeWhatEatingAndSowingFreeUp() {
        Scenario sc = ForecastSamples.colony(2, 0, 8, 64);
        Scenario.Settlement s = sc.colonies().get(0).settlements().get(0);
        Scenario.Settlement full = new Scenario.Settlement(s.id(), s.name(), s.day(), s.hourIndex(), s.lastHour(), s.carryServings(),
                s.carryPoints(), s.portioning(), s.foodOrder(), s.portions(), s.demand(), s.today(), s.stockAvg(), s.mealValue(),
                s.mealMeals(), new Scenario.Store(s.store().stock(), Map.of(), List.of()), s.wages(), s.wants(), s.villagers(), s.farms(),
                s.desks());
        Scenario.Colony c = sc.colonies().get(0);
        Scenario sc2 = new Scenario(sc.version(), sc.name(), sc.gameTime(), sc.dayTime(), sc.daylight(), sc.randomTickSpeed(), sc.economy(),
                sc.rules(), sc.mainCrops(), sc.items(), sc.crops(), List.of(new Scenario.Colony(c.id(), c.day(), c.labour(), c.today(),
                c.farms(), c.researchPool(), List.of(full))));
        Output.Kept full2 = run(sc2, List.of(), 6, 1, 1), open = run(sc, List.of(), 6, 1, 1);
        int harvestsFull = full2.settlements.stream().mapToInt(Rows.Settlement::harvests).sum();
        int harvestsOpen = open.settlements.stream().mapToInt(Rows.Settlement::harvests).sum();
        assertTrue(harvestsFull < harvestsOpen, harvestsFull + " vs " + harvestsOpen);
        for (Rows.Market m : full2.market) assertTrue(m.stock() <= 64, "stock " + m.stock());
    }

    @Test
    void scenariosRoundTripThroughJson() throws Exception {
        Scenario sc = ForecastSamples.colony(2, 2, 4, 64);
        Path file = Files.createTempFile("scenario", ".json");
        Forecast.write(sc, file);
        assertEquals(Json.write(sc), Json.write(Forecast.read(file)));
        assertTrue(Files.readString(file).contains("\n  \"name\": \"sample\""));
    }

    @Test
    void eventsAreReadFromAList() throws Exception {
        Path file = Files.createTempFile("events", ".json");
        Files.writeString(file, "[{\"day\": 1.5, \"kind\": \"stock\", \"item\": \"minecraft:carrot\", \"amount\": 64}]");
        List<Event> ev = Forecast.readEvents(file);
        assertEquals(1, ev.size());
        assertEquals(1.5 * 24000 + 100, ev.get(0).tick(100), 0);
    }

    @Test
    void theSummarySpreadsAcrossRuns() {
        assertEquals(2.5, Forecast.quantile(new double[]{1, 2, 3, 4}, 0.5), 0);
        assertEquals(1.3, Forecast.quantile(new double[]{1, 2, 3, 4}, 0.1), 1e-12);
        Output.Kept k = run(ForecastSamples.colony(2, 2, 8, 64), List.of(), 3, 4, 1);
        List<Forecast.Summary> s = Forecast.summary(k);
        Forecast.Summary stock = s.stream().filter(x -> x.table().equals("market") && x.metric().equals("stock") && x.day() == 2)
                .findFirst().orElseThrow();
        assertEquals(4, stock.runs());
        assertTrue(stock.min() <= stock.p10() && stock.p10() <= stock.p50() && stock.p50() <= stock.p90() && stock.p90() <= stock.max());
    }

    @Test
    void csvFilesHaveHeadersAndRows() throws Exception {
        Path dir = Files.createTempDirectory("forecast");
        Forecast.writeCsv(run(ForecastSamples.colony(2, 2, 8, 64), List.of(), 2, 2, 1), dir);
        List<String> market = Files.readAllLines(dir.resolve("market.csv"));
        assertEquals("run,day,settlement,item,stock,demand,cover,labour,scarcity,value", market.get(0));
        assertTrue(market.size() > 2);
        assertTrue(Files.readAllLines(dir.resolve("summary.csv")).get(0).startsWith("table,day,settlement,subject,metric,runs,mean"));
        for (String f : new String[]{"villagers.csv", "settlements.csv", "colony.csv"}) assertTrue(Files.exists(dir.resolve(f)));
    }
}
