package dev.concord.sim.forecast;

/**
 * What a forecast reports, a row per day: day 0 is the rest of the day it started on. Each
 * settlement's rows come at its day's close (its payday); market figures are the means of the
 * day's hourly samples, as in the Market page's daily history.
 */
public final class Rows {
    private Rows() {
    }

    /** An item's market here: stock, demand a day, days of cover (blank without demand), labour per unit, scarcity, value. */
    public record Market(int run, long day, String settlement, String item, double stock, double demand, double cover, double labour,
                         double scarcity, double value) {
    }

    /**
     * A villager at payday: hunger owed, how well fed lately (0..1.2), today's pay against the going
     * wage and its recent average, loyalty, productivity, fatigue and strained days, value made a
     * day, meals a day, the going wage, and what they got: meals' share and the basket.
     */
    public record Villager(int run, long day, String settlement, String villager, String name, double hunger, double fed, double pay,
                           double payAverage, double loyalty, double productivity, double fatigue, int strain, double valueMade,
                           double mealsPerDay, double going, double mealsPaid, double basket) {
    }

    /**
     * A settlement's day: villagers, servings wanted and given at its sittings, servings in store at
     * the close, harvests, plots in all and those left untended, ripe plots waiting, and a meal's value.
     */
    public record Settlement(int run, long day, String settlement, int villagers, double servingsWanted, double servingsGiven,
                             double servingsInStore, int harvests, int plots, int untended, int ripe, double mealValue) {
    }

    /** A colony's day: research points made, and the pool after. */
    public record Colony(int run, long day, String colony, double research, double pool) {
    }
}
