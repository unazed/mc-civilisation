package dev.concord.sim.forecast;

import dev.concord.sim.Fatigue;
import dev.concord.sim.Hunger;
import dev.concord.sim.Loyalty;
import dev.concord.sim.Market;
import dev.concord.sim.Timetables;
import dev.concord.sim.econ.PayModule;
import dev.concord.sim.econ.Trace;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A small colony to forecast: farmers on a carrot farm, some idle mouths, a stock of carrots. */
public final class ForecastSamples {
    public static final Hunger.Params HUNGER = new Hunger.Params(16, 8, 10, 0.4, 3, -0.5, 1.5, 10);
    public static final Trace.Settings SETTINGS = new Trace.Settings(HUNGER, new Market.Params(3, 0.5, 0.5, 3), 5, 6, 0.3, 0.3, 0.5,
            1.25, 3, 0.5, 0.1, 6, 8000, 10, Timetables.mask(6, 18), Timetables.mask(6, 22), false);
    public static final Scenario.Rules RULES = new Scenario.Rules(new Fatigue.Params(8, 1, 4, 0.5, 8, 0.04, 0.4, 40, 3, 0.25, 0),
            new Loyalty.Effects(1.1, 0.01, 0.8), 20, 100, 1.5, 32);
    public static final String CARROT = "minecraft:carrot", WHEAT = "minecraft:wheat", SEEDS = "minecraft:wheat_seeds", COLONY = "00000000-0000-0000-0000-0000000000c0",
            SETTLEMENT = "00000000-0000-0000-0000-0000000000a0", FARM = "1000";
    public static final long START = 10 * 24000L + 500;

    private ForecastSamples() {
    }

    /** Carrots: 1 plus three tries at 4/7 each, as vanilla's loot table gives. */
    static List<Scenario.Harvest> carrotHarvests() {
        // binomial odds out of 7^3 = 343: 3^3, 3 * 4 * 3^2, 3 * 4^2 * 3, 4^3
        int[] ways = {27, 108, 144, 64};
        List<Scenario.Harvest> out = new ArrayList<>();
        for (int extra = 0; extra <= 3; extra++) out.add(new Scenario.Harvest(ways[extra], List.of(new Scenario.Drop(CARROT, 1 + extra))));
        return out;
    }

    /**
     * farmers work the farm 06–14; idle villagers don't work; plots is the farm's side (a square of
     * plots), stock the carrots in store.
     */
    public static Scenario colony(int farmers, int idle, int side, long stock) {
        return colony(farmers, idle, side, stock, false);
    }

    /** With wheat: half the farm grows wheat (seeds drop with it), and there are seeds in store. */
    public static Scenario colony(int farmers, int idle, int side, long stock, boolean wheat) {
        List<Scenario.Villager> villagers = new ArrayList<>();
        for (int i = 0; i < farmers + idle; i++) {
            boolean farms = i < farmers;
            List<String> hours = Arrays.asList(new String[24]);
            if (farms) for (int h = 6; h < 14; h++) hours.set(h, FARM);
            villagers.add(new Scenario.Villager(new UUID(1, i + 1).toString(), (farms ? "Farmer " : "Idler ") + (i + 1), 1000 + i, farms,
                    hours, farms ? Timetables.mask(6, 14) : 0, farms ? 8 : 0, 0, farms ? "farmer" : null,
                    new Scenario.Appetite(0, 0, START, 0, 0, -1), new double[0], new double[0], -1, 0, 0, 0, 0,
                    new Scenario.Work(0, 0, 0, -1), 1, 1));
        }
        List<Scenario.Plot> plots = new ArrayList<>();
        for (int x = 0; x < side; x++) {
            for (int z = 0; z < side; z++) {
                plots.add(new Scenario.Plot(x, 64, z, 0, wheat && x % 2 == 0 ? SEEDS : CARROT, (x * 7 + z * 3) % 8, 10f, true, true));
            }
        }
        Map<String, Long> store = new LinkedHashMap<>();
        store.put(CARROT, stock);
        if (wheat) store.put(SEEDS, 16L);
        long offset = 100 + Math.floorMod(UUID.fromString(SETTLEMENT).hashCode(), 200);
        long colonyOffset = Math.floorMod(UUID.fromString(COLONY).hashCode(), 100);
        Scenario.Settlement s = new Scenario.Settlement(SETTLEMENT, "Ashby", Math.floorDiv(START - offset, 24000L),
                Math.floorDiv(START, 1000L), Math.floorDiv(START - offset, 1000L), 0, 0, "fair", "cheapest", Map.of(), Map.of(), Map.of(),
                Map.of(), 0, 0, new Scenario.Store(store, null, null), Map.of("farmer", List.<PayModule.Line>of()), Map.of(), villagers,
                side > 0 ? List.of(new Scenario.Farm(FARM, wheat ? new LinkedHashMap<>(Map.of(CARROT, 50, SEEDS, 50)) : Map.of(CARROT, 100),
                        plots)) : List.of(), List.of());
        Scenario.Colony c = new Scenario.Colony(COLONY, Math.floorDiv(START - colonyOffset, 24000L), Map.of(), Map.of(), Map.of(), 0,
                List.of(s));
        Map<String, Scenario.Item> items = Map.of(CARROT, new Scenario.Item(3, 1.2, 64, true, 0.3, List.of()),
                WHEAT, new Scenario.Item(0, 0, 64, false, 0.1, List.of()), SEEDS, new Scenario.Item(0, 0, 64, false, 0.1, List.of()));
        Map<String, Scenario.Crop> crops = new LinkedHashMap<>();
        crops.put(CARROT, new Scenario.Crop(7, 1, carrotHarvests()));
        crops.put(SEEDS, new Scenario.Crop(7, 1, List.of(
                new Scenario.Harvest(1, List.of(new Scenario.Drop(WHEAT, 1), new Scenario.Drop(SEEDS, 1))),
                new Scenario.Harvest(3, List.of(new Scenario.Drop(WHEAT, 1), new Scenario.Drop(SEEDS, 2))),
                new Scenario.Harvest(3, List.of(new Scenario.Drop(WHEAT, 1), new Scenario.Drop(SEEDS, 3))),
                new Scenario.Harvest(1, List.of(new Scenario.Drop(WHEAT, 1), new Scenario.Drop(SEEDS, 4))))));
        return new Scenario(Scenario.VERSION, "sample", START, START, true, 3, SETTINGS, RULES,
                Map.of(SEEDS, WHEAT, CARROT, CARROT), items, crops, List.of(c));
    }
}
