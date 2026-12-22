package dev.concord.sim.econ;

import dev.concord.sim.Hunger;
import dev.concord.sim.Market;

import java.util.List;

/**
 * One step of the economy, as the Probe sees it: every input the step read and every output it
 * wrote, so the step can be replayed from the record alone (with the Settings from the Start
 * record). Times are game ticks; ids are strings (UUIDs, item ids). Plain data, written as JSON
 * lines by TraceCodec. Adding a step means adding a record here; nothing else needs to know.
 */
public sealed interface Trace {
    long time();

    /** The config in force, at the start of a trace. */
    record Settings(Hunger.Params hunger, Market.Params market, double mealPoints, int mealHistory, double dailyWeight,
                    double wageShare, double unwantedFactor, double payCap, int payHistory, double baseMealHours,
                    double baseItemHours, int dayStart, int fallbackTicks, int midMealHours, int farmWindow, int studyWindow,
                    boolean mealHours) {
    }

    record Start(long time, String name, Settings settings) implements Trace {
    }

    /** A villager's hunger brought up to date (every 100 ticks for a loaded settlement). */
    record HungerStep(long time, String settlement, String villager, long updated, long farm, long farmMark, long study,
                      long studyMark, double hunger, double accrued, double hungerAfter, double accruedAfter) implements Trace {
    }

    /** One villager looked at for a sitting: their work hours, sitting hours, last sitting, and whether they're due. */
    record Candidate(String villager, int workMask, List<Integer> slots, long lastSitting, boolean due, int meal) {
    }

    /** Who's due to eat: emitted when the clock hour moves on, or when anyone is due on the still-clock timer. */
    record Due(long time, String settlement, long hourBefore, long hourAfter, boolean daylight, int every,
               List<Candidate> villagers) implements Trace {
    }

    /** A due villager at a sitting: wanted servings and what they got (share, meals, fed score); want 0 means they skipped it. */
    record Diner(String villager, double accrued, double want, double accruedAfter, long tenure, double fedAvg,
                 double hunger, double share, double meals, double score, double hungerAfter) {
    }

    /** A food in the stockpiles as the sitting found it (scan order): which stockpile, item, count, nutrition, portion, plainness. */
    record Food(int stockpile, String item, long count, double points, double portion, double plainness) {
    }

    /** One draw: the food, how many were needed, how many came out, and the value each was counted at. */
    record Draw(int stockpile, String item, int need, int got, double value) {
    }

    record Sitting(long time, String settlement, String portioning, String foodOrder, double carryRaw, double carryServings,
                   double carryPoints, List<Diner> diners, List<Food> foods, List<Draw> draws, double servings, double points,
                   double leftServings, double leftPoints) implements Trace {
    }

    /** Something taken from the stockpiles: kind is 0 meal, 1 wage, 2 other use. */
    record Drew(long time, String settlement, String item, int count, int kind) implements Trace {
    }

    /** A harvest: the farm, the crop's seed, what dropped, and what counted as its output (seeds dropped unless that's all). */
    record Harvest(long time, String settlement, long farm, String seed, List<Weighted> drops, List<Weighted> counted)
            implements Trace {
    }

    /** A key with a number: an item and a count or weight, a villager and a share. */
    record Weighted(String key, double weight) {
    }

    /** A demand line at the day's close: the average before (null: none), today's draws (null: none), the average after (null: dropped). */
    record DemandRow(String item, double[] before, double[] today, double[] after) {
    }

    record DemandClose(long time, String settlement, long day, double weight, List<DemandRow> rows) implements Trace {
    }

    /** A crop's output at a farm today: load of its harvests, units, and the labour per unit it was valued at. */
    record CropRow(String item, double load, double units, double labour) {
    }

    /** A farm's day: worker ticks, hour shares by item (from the mix, else the harvests), crops, worker weights, value made. */
    record FarmDay(long farm, double ticks, List<Weighted> shares, List<CropRow> crops, List<Weighted> workers, double value) {
    }

    /** A labour line: hours and units (rolling average before, null if none; today; after, null if dropped). */
    record LabourRow(String item, double[] before, double[] today, double[] after) {
    }

    /** A villager's value made: average before (-1 none), today from farms, research points today, average after. */
    record ValueRow(String villager, double before, double fromFarms, double points, double after) {
    }

    /** crops: the items whose labour is averaged over longer (null in traces from before it was). */
    record ColonyClose(long time, String colony, long day, boolean first, double weight, List<FarmDay> farms,
                       List<LabourRow> labour, double perPoint, List<ValueRow> values, List<String> crops) implements Trace {
    }

    /** What a standard meal was worth at payday: from today's meal draws (value, meals), or from the store. */
    record MealValue(double drawnValue, double drawnMeals, boolean fromStore, double value) {
    }

    /** A wage basket line: item, count promised, count got, value each, whether the profession wants it. */
    record BasketLine(String item, int count, int got, double value, boolean wanted) {
    }

    /** One villager's payday. */
    record Pay(String villager, long arrived, String profession, double farmHours, double studyHours, long farmWorked,
               long studyWorked, double valueMade, double[] meals, double perDay, double subsistence, double going,
               double mealsPaid, List<BasketLine> basket, double basketValue, double ratio, double[] payBefore,
               double[] payAfter) {
    }

    record Payday(long time, String settlement, MealValue mealValue, List<Pay> pays) implements Trace {
    }

    /** An item's average stock rolled on: before (NaN: none), the count now, in demand or not, after (NaN: dropped). */
    record AvgRow(String item, double before, double now, boolean demanded, double after) {
    }

    /** An item's hourly market sample: stock, the average scarcity used, demand a day, labour, scarcity. */
    record SampleRow(String item, double stock, double average, double demand, double labour, double scarcity) {
    }

    record StockHour(long time, String settlement, long hour, double weight, List<AvgRow> averages, List<SampleRow> samples)
            implements Trace {
    }
    /** A villager who could check for a birth: traits, loyalty, and the tick they rest until (only later can they check). */
    record Prospect(String villager, double foresight, double optimism, double loyalty, long restUntil) {
    }

    /** One birth check: the cover projected, the chance (0: not enough food in view, or restless), the roll, due tick (-1: none). */
    record Check(String villager, double projected, double chance, double roll, long due) {
    }

    /**
     * A settlement's birth check at its day close: servings in store and eaten a day, population,
     * the rules, the streak before and after (with the cover at its first close), the trend a day,
     * who isn't expecting (those resting can't check), every draw in order (picks, then one roll
     * per pick), and the checks.
     */
    record BirthCheck(long time, String settlement, long day, double servings, double perDay, int population,
                      BirthModule.Rules rules, int streakBefore, double firstBefore, int streakAfter, double firstAfter,
                      double trend, List<Prospect> prospects, double[] draws, List<Check> checks) implements Trace {
    }

    /** A birth: the parent's traits, the rules, the two draws, the child and its traits, and when each stops resting. */
    record Born(long time, String settlement, String parent, double parentForesight, double parentOptimism,
                BirthModule.Rules rules, double[] draws, String child, double foresight, double optimism, long parentRest,
                long childRest) implements Trace {
    }
    /**
     * A worker's day of walking: path lengths, the rules, how real walks have run, the two draws,
     * the day's multiplier, ticks of walking and eating inside work hours, ticks walked outside them,
     * hauling ticks an item.
     */
    record TravelDay(long time, String settlement, String villager, TravelModule.Legs legs, TravelModule.Rules rules,
                     TravelModule.Walking walking, double[] draws, double multiplier, double inWork, double outside,
                     double haulPerItem) implements Trace {
    }
}
