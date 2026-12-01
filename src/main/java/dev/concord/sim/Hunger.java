package dev.concord.sim;

import java.util.ArrayList;
import java.util.List;

/**
 * Villager hunger, in standard meals (5 nutrition points each). Hunger builds by the hour at a
 * rate set by what they're doing (farm work fastest, study a little slower, free time and sleep
 * slowest), eased by skill, and is eaten off at up to three sittings a day placed around their
 * timetable: on waking, at the meal hour, and after work. (Before meal hours: midday when the day
 * was long, still used to replay old traces.) Plain Java, unit tested.
 */
public final class Hunger {
    /**
     * freeHours/manualHours/studyHours: hours of that activity that make one meal of hunger.
     * skillRelief: how much skill eases it (rate ÷ (1 + relief × (skill − 1))). cap and floor bound
     * hunger (a deficit, and being full); maxServings is the most eaten at one sitting; a work span
     * of midMealHours or more gets a midday meal.
     */
    public record Params(double freeHours, double manualHours, double studyHours, double skillRelief,
                         double cap, double floor, double maxServings, int midMealHours) {
    }

    private Hunger() {
    }

    private static double eased(double perHour, double skill, Params p) {
        return perHour / (1 + p.skillRelief() * Math.max(0, skill - 1));
    }

    /** Meals of hunger per hour of farm work at this skill multiplier. */
    public static double manualRate(double skill, Params p) {
        return eased(1 / p.manualHours(), skill, p);
    }

    public static double studyRate(double skill, Params p) {
        return eased(1 / p.studyHours(), skill, p);
    }

    public static double freeRate(Params p) {
        return 1 / p.freeHours();
    }

    /** Meals of hunger some hours of each activity make. */
    public static double amount(double farmHours, double studyHours, double freeHours, double farmSkill, double studySkill, Params p) {
        return farmHours * manualRate(farmSkill, p) + studyHours * studyRate(studySkill, p) + freeHours * freeRate(p);
    }

    /** Hunger after some hours of each activity, kept between the floor and the cap. */
    public static double accrue(double hunger, double farmHours, double studyHours, double freeHours,
                                double farmSkill, double studySkill, Params p) {
        return bound(hunger + amount(farmHours, studyHours, freeHours, farmSkill, studySkill, p), p);
    }

    public static double bound(double hunger, Params p) {
        return Math.max(p.floor(), Math.min(p.cap(), hunger));
    }

    /** Meals a day a timetable costs: its farm and study hours, the rest free. */
    public static double perDay(double farmHours, double studyHours, double farmSkill, double studySkill, Params p) {
        double free = Math.max(0, 24 - farmHours - studyHours);
        return farmHours * manualRate(farmSkill, p) + studyHours * studyRate(studySkill, p) + free * freeRate(p);
    }

    /**
     * Servings served at a sitting: the hunger built since the last one, to the nearest half meal, at
     * most maxServings (0: not hungry yet). A deficit from rationing doesn't add servings: the
     * chief serves what the sitting is for.
     */
    public static double servings(double hunger, Params p) {
        double s = Math.round(hunger * 2) / 2.0;
        return Math.max(0, Math.min(p.maxServings(), s));
    }

    /** How well a sitting fed them: meals eaten over servings wanted, 0 to 1.2 (overindulging passes 1). */
    public static double fed(double eaten, double wanted) {
        if (wanted <= 0) return 1;
        return Math.max(0, Math.min(1.2, eaten / wanted));
    }

    /** A sitting: its clock hour and why it's then ("wake", "midday", "after_work", or "evening" without work). */
    public record Sitting(int hour, String kind) {
    }

    /** Clock hours of a villager's sittings (see {@link #sittings}). */
    public static List<Integer> slots(int workMask, int wake, int evening, int midMealHours) {
        return slots(workMask, -1, wake, evening, midMealHours);
    }

    /** Clock hours of a villager's sittings, with their meal hour (-1: the old midday rule). */
    public static List<Integer> slots(int workMask, int meal, int wake, int evening, int midMealHours) {
        List<Integer> out = new ArrayList<>();
        for (Sitting s : sittings(workMask, meal, wake, evening, midMealHours)) out.add(s.hour());
        return out;
    }

    /**
     * A villager's sittings with a meal hour: on waking (when work starts), at the meal hour, and
     * after work (without work: wake, meal and evening). Hours are distinct, in that order.
     * workMask is the hours worked (the meal hour isn't). meal < 0 falls back to the midday rule.
     */
    public static List<Sitting> sittings(int workMask, int meal, int wake, int evening, int midMealHours) {
        if (meal < 0) return sittings(workMask, wake, evening, midMealHours);
        List<Sitting> base = sittings(workMask, wake, evening, Integer.MAX_VALUE);
        List<Sitting> out = new ArrayList<>();
        java.util.Set<Integer> hours = new java.util.HashSet<>();
        Sitting first = base.get(0);
        out.add(first);
        hours.add(first.hour());
        if (hours.add(Math.floorMod(meal, 24))) out.add(new Sitting(Math.floorMod(meal, 24), "meal"));
        for (int i = 1; i < base.size(); i++) {
            Sitting s = base.get(i);
            if (hours.add(s.hour())) out.add(s);
        }
        return out;
    }

    /**
     * A villager's sittings from the hours they work (a 24-bit mask): on waking (when work starts),
     * after work, and midday if the span is midMealHours or more. Split shifts count as one span
     * from the start after the longest break. Without work: wake and evening.
     */
    public static List<Sitting> sittings(int workMask, int wake, int evening, int midMealHours) {
        List<Sitting> out = new ArrayList<>();
        if (workMask == 0) {
            out.add(new Sitting(Math.floorMod(wake, 24), "wake"));
            if (Math.floorMod(evening, 24) != Math.floorMod(wake, 24)) out.add(new Sitting(Math.floorMod(evening, 24), "evening"));
            return out;
        }
        if (Timetables.hours(workMask) >= 24) {
            out.add(new Sitting(Math.floorMod(wake, 24), "wake"));
            out.add(new Sitting(Math.floorMod(wake + 8, 24), "midday"));
            out.add(new Sitting(Math.floorMod(wake + 16, 24), "after_work"));
            return out;
        }
        // The longest run of free hours, cyclically: work starts where it ends.
        int bestStart = -1, bestLen = 0;
        for (int h = 0; h < 24; h++) {
            if (Timetables.covers(workMask, h) || !Timetables.covers(workMask, h - 1)) continue;
            int len = 0;
            while (len < 24 && !Timetables.covers(workMask, h + len)) len++;
            if (len > bestLen) {
                bestLen = len;
                bestStart = h;
            }
        }
        int start = Math.floorMod(bestStart + bestLen, 24);
        int span = 24 - bestLen;
        int end = Math.floorMod(start + span, 24);
        out.add(new Sitting(start, "wake"));
        if (span >= midMealHours) out.add(new Sitting(Math.floorMod(start + span / 2, 24), "midday"));
        if (end != start) out.add(new Sitting(end, "after_work"));
        return out;
    }
}
