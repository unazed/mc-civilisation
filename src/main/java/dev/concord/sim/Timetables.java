package dev.concord.sim;

import java.util.List;
import java.util.Locale;

/**
 * Work timetables. A week is seven days under one name, and a villager keeps one week; each day
 * (a Timetable) is a list of blocks, each a kind of work over a span of clock
 * hours: "job" is whatever job allocation gives the villager (in as many stretches a day as wanted); every profession's block kind
 * (Professions: farm, bake, study) is filled by shift allocation. Hours are kept as 24-bit masks
 * (bit h = the hour starting h:00), and a block may run past midnight. Every timetable also has a
 * fixed one-hour meal: work blocks may cover it, but its hour is never worked (see work). Days
 * start at 06:00 (day time 0), so a day's blocks cover 06:00 to 06:00 and a night shift stays in
 * the day it starts. A day with no blocks is a free day. Plain Java, unit tested.
 */
public final class Timetables {
    public static final String JOB = "job", MEAL = "meal";
    /** Days in a week. */
    public static final int DAYS = 7;
    /** Where a timetable's meal hour starts unless it's been moved. */
    public static final int DEFAULT_MEAL = 12;
    /** Every block kind: a job, then each profession's. */
    public static final List<String> KINDS = kinds();

    private static List<String> kinds() {
        List<String> out = new java.util.ArrayList<>();
        out.add(JOB);
        out.addAll(Professions.blocks());
        return List.copyOf(out);
    }

    public record Block(String kind, int start, int end) {
        public int mask() {
            return Timetables.mask(start, end);
        }
    }

    /** A timetable: its work blocks, and the hour its meal starts (one hour, never worked). */
    public record Timetable(String name, List<Block> blocks, int meal) {
        public Timetable(String name, List<Block> blocks) {
            this(name, blocks, DEFAULT_MEAL);
        }

        /** The meal hour as a mask. */
        public int mealMask() {
            return 1 << Math.floorMod(meal, 24);
        }

        /** A block's hours that are worked: all of them but the meal hour. */
        public int work(Block b) {
            return b.mask() & ~mealMask();
        }

        /** The same timetable with other blocks (the meal stays). */
        public Timetable with(List<Block> blocks) {
            return new Timetable(name, blocks, meal);
        }

        /** Every worked hour some block covers. */
        public int mask() {
            int m = 0;
            for (Block b : blocks) m |= b.mask();
            return m & ~mealMask();
        }

        public boolean hasJob() {
            return blocks.stream().anyMatch(b -> b.kind().equals(JOB));
        }
    }

    /** A week: a name and its seven days (each carrying the week's name). */
    public record Week(String name, List<Timetable> days) {
        /** What a job's own week is named: this and its profession's id. */
        public static final String JOBS = "job:";

        /** The profession whose own week goes by this name, or null. */
        public static Professions.Profession job(String name) {
            return name.startsWith(JOBS) ? Professions.byId(name.substring(JOBS.length())) : null;
        }

        public Week {
            if (days.size() != DAYS) throw new IllegalArgumentException("a week has " + DAYS + " days");
            days = List.copyOf(days);
        }

        /** Every day the same. */
        public static Week of(Timetable day) {
            return new Week(day.name(), java.util.Collections.nCopies(DAYS, day));
        }

        public Timetable day(int day) {
            return days.get(Math.floorMod(day, DAYS));
        }

        /** The same week with this day replaced. */
        public Week with(int day, Timetable t) {
            List<Timetable> next = new java.util.ArrayList<>(days);
            next.set(Math.floorMod(day, DAYS), new Timetable(name, t.blocks(), t.meal()));
            return new Week(name, next);
        }

        /** The same week under another name. */
        public Week named(String name) {
            List<Timetable> next = new java.util.ArrayList<>();
            for (Timetable t : days) next.add(new Timetable(name, t.blocks(), t.meal()));
            return new Week(name, next);
        }

        /** Whether any day has a job block. */
        public boolean hasJob() {
            return days.stream().anyMatch(Timetable::hasJob);
        }
    }

    private Timetables() {
    }

    /** The day of the week of a level's day time: a day starts at 06:00 (day time 0). */
    public static int day(long dayTime) {
        return (int) Math.floorMod(Math.floorDiv(dayTime, 24000L), (long) DAYS);
    }

    /** A block's slot in a week: where villagers keep the workplace of block i of a day. */
    public static int slot(int day, int block) {
        return Math.floorMod(day, DAYS) * 100 + block;
    }

    /** Hours from start (inclusive) to end (exclusive), 0 to 24, wrapping past midnight when end <= start. */
    public static int mask(int start, int end) {
        start = Math.floorMod(start, 24);
        if (end == 24) end = 0;
        end = Math.floorMod(end, 24);
        int m = 0;
        int h = start;
        do {
            m |= 1 << h;
            h = (h + 1) % 24;
        } while (h != end);
        return m;
    }

    public static int hours(int mask) {
        return Integer.bitCount(mask);
    }

    public static boolean covers(int mask, int hour) {
        return (mask >> Math.floorMod(hour, 24) & 1) != 0;
    }

    /** The clock hour of a level's day time (day time 0 is 06:00). */
    public static int hour(long dayTime) {
        return (int) ((Math.floorMod(dayTime, 24000L) / 1000 + 6) % 24);
    }

    /** The clock time of a level's day time as a fraction of hours (0 to 24). Sunrise is 06:00, sunset about 18:00 to 19:00. */
    public static double hours(long dayTime) {
        return (Math.floorMod(dayTime, 24000L) / 1000.0 + 6) % 24;
    }

    /** "14:35". */
    public static String clock(long dayTime) {
        int minutes = (int) (hours(dayTime) * 60);
        return String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60);
    }

    /**
     * The hours a block actually counts: its own, inside the window of its kind (windows by block
     * kind; a job block, or a kind with none: any workplace's).
     */
    public static int effective(Block b, java.util.Map<String, Integer> windows) {
        Integer window = windows.get(b.kind());
        if (window == null) {
            window = 0;
            for (int w : windows.values()) window |= w;
        }
        return b.mask() & window;
    }

    /** One block over a day's worth of default work hours from `start`. */
    public static Timetable standard(int start, double hours) {
        int h = (int) Math.max(1, Math.min(24, Math.round(hours)));
        return new Timetable("", List.of(new Block(JOB, start, (start + h) % 24 == 0 ? 24 : (start + h) % 24)));
    }

    /**
     * The standard day with its meal at `meal`: one job block a day's worth of work hours long,
     * stretched by an hour when the meal falls inside it, so the work done stays the same.
     */
    public static Timetable standard(int start, double hours, int meal) {
        int h = (int) Math.max(1, Math.min(23, Math.round(hours)));
        int len = covers(mask(start, start + h), meal) ? h + 1 : h;
        int end = (start + len) % 24 == 0 ? 24 : (start + len) % 24;
        return new Timetable("", List.of(new Block(JOB, start, end)), meal);
    }

    /**
     * A week with its days' work moved later by so many hours, as far as it still ends by `until` (a
     * market's shopkeeper serves when the rest are off): the hours worked stay the same whether the meal
     * falls inside them or not. A day of anything but one job block, or of one that runs past midnight, is left as it is.
     */
    public static Week later(Week w, int hours, int until) {
        List<Timetable> days = new java.util.ArrayList<>();
        for (Timetable t : w.days()) {
            Block b = t.blocks().size() == 1 ? t.blocks().get(0) : null;
            if (b == null || !b.kind().equals(JOB) || b.end() <= b.start()) {
                days.add(t);
                continue;
            }
            int worked = hours(t.work(b));
            Block moved = b;
            for (int by = 1; by <= hours; by++) {
                int start = b.start() + by, end = start + worked;
                if (start <= t.meal() && t.meal() < end) end++;
                if (end > until) break;
                moved = new Block(JOB, start, end);
            }
            days.add(t.with(List.of(moved)));
        }
        return new Week(w.name(), days);
    }

    /** Why a block can't be added to these (a lang key suffix), or null if it can. */
    public static String problem(List<Block> blocks, Block add) {
        if (!KINDS.contains(add.kind())) return "kind";
        if (add.start() < 0 || add.start() > 23 || add.end() < 0 || add.end() > 24 || add.start() == add.end()) return "hours";
        for (Block b : blocks) if ((b.mask() & add.mask()) != 0) return "overlap";
        return null;
    }

    /** "06–14" style. */
    public static String span(Block b) {
        return String.format(Locale.ROOT, "%02d–%02d", b.start(), b.end());
    }
}
