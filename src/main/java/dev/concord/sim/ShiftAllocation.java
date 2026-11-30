package dev.concord.sim;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fills timetable blocks of a set kind ("farm 6–12") with a workplace of that kind. A workplace
 * wants so many worker-hours a day and has a window of hours it can be worked in, and some only
 * seat so many at once (a desk, one). Each block goes, longest-serving villager first, to the
 * workplace it can do the most for: one it can still help (high priority first, food before
 * research, then most hours still wanted), else one with room. A block stays where it was while
 * that workplace still wants it. The hours blocks cover come back so job allocation only staffs
 * what's left. Plain Java, unit tested.
 */
public final class ShiftAllocation {
    /** seats: most at once, 0 for no limit. window: the hours it can be worked. */
    public record Place(String key, String kind, int priority, int kindOrder, double wantedHours, int seats, int window) {
    }

    /** One block of a villager's timetable: its index, kind, hours, and where it was last time (or null). */
    public record Shift(String worker, int block, String kind, int mask, long arrived, String previous) {
        public String id() {
            return worker + "#" + block;
        }
    }

    /** Where each block goes (null: nowhere), and the worker-hours placed at each workplace. */
    public record Result(Map<String, String> placed, Map<String, Double> covered) {
    }

    private ShiftAllocation() {
    }

    public static Result assign(List<Place> places, List<Shift> shifts) {
        List<Shift> order = new ArrayList<>(shifts);
        order.sort(Comparator.comparingLong(Shift::arrived).thenComparing(Shift::worker).thenComparingInt(Shift::block));
        Map<String, Double> covered = new HashMap<>();
        Map<String, int[]> seated = new HashMap<>();
        for (Place p : places) {
            covered.put(p.key(), 0.0);
            seated.put(p.key(), new int[24]);
        }
        Map<String, String> placed = new LinkedHashMap<>();
        for (Shift s : order) {
            Place pick = null;
            double pickHelp = 0;
            Place previous = null;
            for (Place p : places) {
                if (!p.kind().equals(s.kind())) continue;
                int hours = Timetables.hours(s.mask() & p.window());
                if (hours == 0 || !room(p, s.mask(), seated.get(p.key()))) continue;
                if (p.key().equals(s.previous())) previous = p;
                double help = Math.min(hours, Math.max(0, p.wantedHours() - covered.get(p.key())));
                if (pick == null || better(p, help, pick, pickHelp)) {
                    pick = p;
                    pickHelp = help;
                }
            }
            if (previous != null) {
                double help = Math.min(Timetables.hours(s.mask() & previous.window()),
                        Math.max(0, previous.wantedHours() - covered.get(previous.key())));
                if (help > 0 || pickHelp == 0) pick = previous;
            }
            placed.put(s.id(), pick == null ? null : pick.key());
            if (pick == null) continue;
            int m = s.mask() & pick.window();
            covered.merge(pick.key(), (double) Timetables.hours(m), Double::sum);
            int[] seats = seated.get(pick.key());
            for (int h = 0; h < 24; h++) if (Timetables.covers(m, h)) seats[h]++;
        }
        return new Result(placed, covered);
    }

    private static boolean room(Place p, int mask, int[] seated) {
        if (p.seats() <= 0) return true;
        int m = mask & p.window();
        for (int h = 0; h < 24; h++) if (Timetables.covers(m, h) && seated[h] >= p.seats()) return false;
        return true;
    }

    private static boolean better(Place a, double helpA, Place b, double helpB) {
        if ((helpA > 0) != (helpB > 0)) return helpA > 0;
        if (a.priority() != b.priority()) return a.priority() > b.priority();
        if (a.kindOrder() != b.kindOrder()) return a.kindOrder() < b.kindOrder();
        if (helpA != helpB) return helpA > helpB;
        return a.key().compareTo(b.key()) < 0;
    }

    /** Heads job allocation should still fill: what's left of the wanted hours over a standard day, rounded up. */
    public static int openings(double wantedHours, double covered, double dayHours) {
        double left = Math.max(0, wantedHours - covered);
        return (int) Math.ceil(left / dayHours - 1e-9);
    }
}
