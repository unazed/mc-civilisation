package dev.concord.sim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A settlement's market history: per item, a few statistics sampled every hour (kept for a week)
 * and at every day's close (kept for a configurable number of days), packed as floats in rings.
 * Skipped hours or days (the settlement was unloaded) are left blank (NaN). Only items that move
 * are tracked, up to a cap. Plain Java, unit tested; saving is EconomyData's.
 */
public final class History {
    public static final int STOCK = 0, DEMAND = 1, COVER = 2, LABOUR = 3, SCARCITY = 4, VALUE = 5, STATS = 6;
    public static final int HOURS = 168;

    public static final class Track {
        public float[] hourly = blank(HOURS);
        public float[] daily;
        /** The last day it moved (was in demand or made here). */
        public long lastActive;

        Track(int days, long day) {
            daily = blank(days);
            lastActive = day;
        }
    }

    public final Map<String, Track> tracks = new HashMap<>();
    /** The last hour and day written (absolute indexes), or Long.MIN_VALUE before the first. */
    public long lastHour = Long.MIN_VALUE, lastDay = Long.MIN_VALUE;
    private int days;

    public History(int days) {
        this.days = Math.max(1, days);
    }

    public int days() {
        return days;
    }

    static float[] blank(int slots) {
        float[] a = new float[slots * STATS];
        Arrays.fill(a, Float.NaN);
        return a;
    }

    /** Changes how many days are kept; existing daily rings are dropped if the size changes. */
    public void setDays(int days) {
        days = Math.max(1, days);
        if (days == this.days) return;
        this.days = days;
        for (Track t : tracks.values()) t.daily = blank(days);
        lastDay = Long.MIN_VALUE;
    }

    private static void clear(float[] ring, int slots, long index) {
        int s = (int) Math.floorMod(index, (long) slots) * STATS;
        Arrays.fill(ring, s, s + STATS, Float.NaN);
    }

    private static void advance(Map<String, Track> tracks, boolean hourly, int slots, long last, long now) {
        long from = last == Long.MIN_VALUE ? now : Math.max(last + 1, now - slots + 1);
        for (long i = from; i <= now; i++) {
            for (Track t : tracks.values()) clear(hourly ? t.hourly : t.daily, slots, i);
        }
    }

    /** Moves on to hour h (blanking any skipped hours). Earlier or same hours are ignored. */
    public boolean startHour(long h) {
        if (lastHour != Long.MIN_VALUE && h <= lastHour) return false;
        advance(tracks, true, HOURS, lastHour, h);
        lastHour = h;
        return true;
    }

    public boolean startDay(long d) {
        if (lastDay != Long.MIN_VALUE && d <= lastDay) return false;
        advance(tracks, false, days, lastDay, d);
        lastDay = d;
        return true;
    }

    /** Forgets every item's history: how many there were. The clock stays, so sampling carries on from the next hour. */
    public int clear() {
        int n = tracks.size();
        tracks.clear();
        return n;
    }

    /** Forgets one item's history; false if it had none. */
    public boolean clear(String item) {
        return tracks.remove(item) != null;
    }

    /** The item's track, made if there's room (null if the cap is reached). */
    public Track track(String item, long day, int cap) {
        Track t = tracks.get(item);
        if (t == null && tracks.size() < cap) {
            t = new Track(days, day);
            tracks.put(item, t);
        }
        return t;
    }

    public void putHour(Track t, float[] values) {
        System.arraycopy(values, 0, t.hourly, (int) Math.floorMod(lastHour, (long) HOURS) * STATS, STATS);
    }

    public void putDay(Track t, float[] values) {
        System.arraycopy(values, 0, t.daily, (int) Math.floorMod(lastDay, (long) days) * STATS, STATS);
    }

    /**
     * The mean of each statistic over a day's 24 hours (hours day×24 to day×24+23), skipping blanks;
     * null if the hourly ring holds none of that day. A statistic blank all day stays NaN.
     */
    public float[] dayMean(String item, long day) {
        Track t = tracks.get(item);
        if (t == null || lastHour == Long.MIN_VALUE) return null;
        double[] sum = new double[STATS];
        int[] n = new int[STATS];
        boolean any = false;
        for (long h = day * 24; h < day * 24 + 24; h++) {
            if (h > lastHour || h <= lastHour - HOURS) continue;
            int s = (int) Math.floorMod(h, (long) HOURS) * STATS;
            for (int i = 0; i < STATS; i++) {
                float v = t.hourly[s + i];
                if (Float.isNaN(v)) continue;
                sum[i] += v;
                n[i]++;
                any = true;
            }
        }
        if (!any) return null;
        float[] out = new float[STATS];
        for (int i = 0; i < STATS; i++) out[i] = n[i] == 0 ? Float.NaN : (float) (sum[i] / n[i]);
        return out;
    }

    /** Drops items that haven't moved for as many days as are kept. */
    public void prune(long day) {
        tracks.values().removeIf(t -> t.lastActive < day - days);
    }

    /** An item's hours, oldest first (HOURS × STATS, ending at lastHour). */
    public float[] hours(String item) {
        return unroll(tracks.get(item), true, HOURS, lastHour);
    }

    /** An item's days, oldest first (days × STATS, ending at lastDay). */
    public float[] dayValues(String item) {
        return unroll(tracks.get(item), false, days, lastDay);
    }

    private static float[] unroll(Track t, boolean hourly, int slots, long last) {
        float[] out = blank(slots);
        if (t == null || last == Long.MIN_VALUE) return out;
        float[] ring = hourly ? t.hourly : t.daily;
        if (ring.length != slots * STATS) return out;
        for (int i = 0; i < slots; i++) {
            long index = last - slots + 1 + i;
            int s = (int) Math.floorMod(index, (long) slots) * STATS;
            System.arraycopy(ring, s, out, i * STATS, STATS);
        }
        return out;
    }

    /** Tracked items, most in demand first (by the latest hour's demand). */
    public List<String> items() {
        List<String> out = new ArrayList<>(tracks.keySet());
        Map<String, Float> demand = new HashMap<>();
        for (String k : out) {
            float d = hours(k)[(HOURS - 1) * STATS + DEMAND];
            demand.put(k, Float.isNaN(d) ? 0 : d);
        }
        out.sort(Comparator.comparing((String k) -> -demand.get(k)).thenComparing(k -> k));
        return out;
    }
}
