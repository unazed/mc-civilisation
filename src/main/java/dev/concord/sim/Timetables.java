package dev.concord.sim;

import java.util.List;
import java.util.Locale;

/**
 * Work timetables. A timetable is a list of blocks, each a kind of work over a span of clock
 * hours: "job" is whatever job allocation gives the villager, "farm" and "study" are filled by
 * shift allocation. Hours are kept as 24-bit masks (bit h = the hour starting h:00), and a
 * block may run past midnight. Plain Java, unit tested.
 */
public final class Timetables {
    public static final String JOB = "job", FARM = "farm", STUDY = "study";
    public static final List<String> KINDS = List.of(JOB, FARM, STUDY);

    public record Block(String kind, int start, int end) {
        public int mask() {
            return Timetables.mask(start, end);
        }
    }

    public record Timetable(String name, List<Block> blocks) {
        /** Every hour some block covers. */
        public int mask() {
            int m = 0;
            for (Block b : blocks) m |= b.mask();
            return m;
        }

        public boolean hasJob() {
            return blocks.stream().anyMatch(b -> b.kind().equals(JOB));
        }
    }

    private Timetables() {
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

    /** The hours a block actually counts: its own, inside the window of its kind (a job block: any workplace's). */
    public static int effective(Block b, int farmWindow, int studyWindow) {
        int window = switch (b.kind()) {
            case FARM -> farmWindow;
            case STUDY -> studyWindow;
            default -> farmWindow | studyWindow;
        };
        return b.mask() & window;
    }

    /** One block over a day's worth of default work hours from `start`. */
    public static Timetable standard(int start, double hours) {
        int h = (int) Math.max(1, Math.min(24, Math.round(hours)));
        return new Timetable("", List.of(new Block(JOB, start, (start + h) % 24 == 0 ? 24 : (start + h) % 24)));
    }

    /** Why a block can't be added to these (a lang key suffix), or null if it can. */
    public static String problem(List<Block> blocks, Block add) {
        if (!KINDS.contains(add.kind())) return "kind";
        if (add.start() < 0 || add.start() > 23 || add.end() < 0 || add.end() > 24 || add.start() == add.end()) return "hours";
        if (add.kind().equals(JOB) && blocks.stream().anyMatch(b -> b.kind().equals(JOB))) return "two_jobs";
        for (Block b : blocks) if ((b.mask() & add.mask()) != 0) return "overlap";
        return null;
    }

    /** "06–14" style. */
    public static String span(Block b) {
        return String.format(Locale.ROOT, "%02d–%02d", b.start(), b.end());
    }
}
