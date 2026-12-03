package dev.concord.heat;

/** A body's recent readings for its charts: one a second over the last 3 game hours (150 points), in memory. */
public final class Readings {
    public static final int SIZE = 150;
    private final float[] times = new float[SIZE];
    private final float[][] values;
    private int next, count;

    public Readings(int series) {
        values = new float[series][SIZE];
    }

    /** At a time (game hours), one value a series. */
    public void add(double hours, double... v) {
        times[next] = (float) hours;
        for (int s = 0; s < values.length; s++) values[s][next] = (float) (s < v.length ? v[s] : Double.NaN);
        next = (next + 1) % SIZE;
        count = Math.min(SIZE, count + 1);
    }

    /** Oldest first: the times, then each series. */
    public float[][] snapshot() {
        float[][] out = new float[values.length + 1][count];
        for (int i = 0; i < count; i++) {
            int at = (next - count + i + SIZE) % SIZE;
            out[0][i] = times[at];
            for (int s = 0; s < values.length; s++) out[s + 1][i] = values[s][at];
        }
        return out;
    }
}
