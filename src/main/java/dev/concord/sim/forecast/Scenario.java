package dev.concord.sim.forecast;

import dev.concord.sim.Fatigue;
import dev.concord.sim.Loyalty;
import dev.concord.sim.econ.LabourValue;
import dev.concord.sim.econ.PayModule;
import dev.concord.sim.econ.Trace;

import java.util.List;
import java.util.Map;

/**
 * A colony as the forecast starts it: everything the economy holds, plus the layout that makes
 * things (farms plot by plot, desks, who works where at each hour). Written by `/concord forecast
 * export`, read by the runner; plain JSON, so it can be edited by hand. Times are game ticks, ids
 * are strings (UUIDs, item ids, block positions as numbers).
 */
public record Scenario(int version, String name, long gameTime, long dayTime, boolean daylight, int randomTickSpeed,
                       Trace.Settings economy, Rules rules, Map<String, String> mainCrops, Map<String, Item> items,
                       Map<String, Crop> crops, List<Colony> colonies) {
    public static final int VERSION = 1;

    /** Config the economy's settings don't cover. */
    public record Rules(Fatigue.Params fatigue, Loyalty.Effects loyalty, double researchBase, double researchDesk, double tending,
                        double plotsPerWorker) {
    }

    /**
     * An item: nutrition villagers get from one (0: not food they eat), plainness (saturation over
     * nutrition), stack size, and for labour values whether it's edible, its base value and its recipes.
     */
    public record Item(double points, double plainness, int stack, boolean edible, double base, List<LabourValue.Recipe> recipes) {
    }

    /**
     * A crop, by its seed item: its last age, the share of random ticks it grows on (beetroot skips
     * a third), and what harvesting a ripe one gives: each outcome's drops (in loot order) and how
     * often it came up when sampled.
     */
    public record Crop(int maxAge, double tickShare, List<Harvest> harvests) {
    }

    public record Harvest(int weight, List<Drop> drops) {
    }

    public record Drop(String item, int count) {
    }

    /** A colony: its labour books (today's so far, and each farm's day so far), research pool, settlements. */
    public record Colony(String id, long day, Map<String, double[]> labour, Map<String, double[]> today, Map<String, FarmDay> farms,
                         double researchPool, List<Settlement> settlements) {
    }

    public record FarmDay(double ticks, Map<String, Double> weight, Map<String, double[]> crops) {
    }

    /**
     * A settlement: its day and clocks, meal carry-over and policies, portions (items a serving, for
     * foods that differ from the standard), demand and stock averages, today's draws, the stockpiles,
     * wage baskets and which items each profession wants, villagers, farms and desks.
     */
    public record Settlement(String id, String name, long day, long hourIndex, long lastHour, double carryServings,
                             double carryPoints, String portioning, String foodOrder, Map<String, Double> portions,
                             Map<String, double[]> demand, Map<String, double[]> today, Map<String, Double> stockAvg,
                             double mealValue, double mealMeals, Store store, Map<String, List<PayModule.Line>> wages,
                             Map<String, List<String>> wants, List<Villager> villagers, List<Farm> farms, List<String> desks) {
    }

    /**
     * The stockpiles: counts by item. With room known, spare is the space left in each item's
     * containers and free lists the empty containers (what each would hold of an item); without
     * it (both null), room is unlimited.
     */
    public record Store(Map<String, Long> stock, Map<String, Long> spare, List<Map<String, Long>> free) {
    }

    /**
     * A villager. hours: where they work at each clock hour (a farm or desk id, null when off);
     * workMask: the hours their sittings go by; farm and study hours a day; their profession.
     */
    public record Villager(String id, String name, long arrived, boolean employed, List<String> hours, int workMask,
                           double farmHours, double studyHours, String profession, Appetite appetite, double[] meals, double[] pay,
                           double valueMade, double valueToday, double pointsToday, long workedFarm, long workedStudy, Work work,
                           double housing, double productivity) {
    }

    /** Hunger owed and built since the last sitting, when it was last brought up to date (and the work ticks then), last sitting. */
    public record Appetite(double hunger, double accrued, long updated, long farmMark, long studyMark, long lastSitting) {
    }

    /** Fatigue, days strained in a row, ticks worked today and which day that is. */
    public record Work(double fatigue, int strain, long today, long day) {
    }

    /** A farm: its controller's id, crop mix (seed to percent; empty: none set yet) and plots in field order. */
    public record Farm(String id, Map<String, Integer> mix, List<Plot> plots) {
    }

    /**
     * A plot: where it is, its field, the crop on it (seed id, "" when bare) and its age, its soil
     * (growth speed before vanilla's row penalty), whether there's light to grow, and whether
     * farmers can reach it.
     */
    public record Plot(int x, int y, int z, int field, String crop, int age, float soil, boolean lit, boolean reachable) {
    }
}
