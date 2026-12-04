package dev.concord.power;

import dev.concord.sim.wind.Wind;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/** The world's wind ({@link Wind}) read from a level: its seed, its clock, its weather. None under a ceiling, nor in the End. */
public final class Winds {
    private static Wind wind;
    private static long seed;

    private Winds() {
    }

    public static Wind of(ServerLevel level) {
        long s = level.getSeed();
        if (wind == null || seed != s) {
            wind = new Wind(s);
            seed = s;
        }
        return wind;
    }

    public static double day(Level level) {
        return level.getGameTime() / 24000.0;
    }

    public static boolean still(Level level) {
        return level.dimensionType().hasCeiling() || level.dimension() == Level.END;
    }

    /** The day's wind for the whole level (m/s), weather in. */
    public static double base(ServerLevel level) {
        if (still(level)) return 0;
        return of(level).base(day(level), level.getRainLevel(1f), level.getThunderLevel(1f));
    }

    /** At a place at the reference height, without gusts: what the map shows. */
    public static double plain(ServerLevel level, double x, double z) {
        return base(level) * of(level).local(x, z, day(level));
    }

    /** At a point (m/s): gusts and height above sea level in. */
    public static double at(ServerLevel level, double x, double y, double z) {
        if (still(level)) return 0;
        Wind w = of(level);
        double day = day(level);
        return base(level) * w.local(x, z, day) * w.gust(x, z, level.getGameTime() / 20.0) * Wind.height(y - level.getSeaLevel());
    }

    /** Where it blows from here (compass bearing, radians). */
    public static double from(ServerLevel level, double x, double z) {
        return of(level).from(x, z, day(level));
    }
}
