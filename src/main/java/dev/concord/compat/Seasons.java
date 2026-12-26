package dev.concord.compat;

import dev.concord.sim.Calendar;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/**
 * The seasons, if a mod brings them (Serene Seasons): Concord has none of its own. With it in the
 * game the calendar is its year (twelve months, each one of its sub-seasons, as long as it's set
 * to make them) and what's sown goes by its fertility; without it, Concord's own calendar and
 * anything sown any day. Everything that touches the mod's classes is in {@link SereneSeasons},
 * which is never loaded unless the mod is.
 */
public final class Seasons {
    private static final boolean PRESENT = net.neoforged.fml.ModList.get().isLoaded("sereneseasons");

    private Seasons() {
    }

    public static boolean present() {
        return PRESENT;
    }

    /** The date in a level: by the seasons' year where there is one, else by Concord's calendar. */
    public static Calendar.Date date(Level level) {
        return date(level, level.getDayTime());
    }

    /** The date at another day time of a level's (when something happened): counted back from today's. */
    public static Calendar.Date date(Level level, long dayTime) {
        Calendar.Date d = PRESENT ? SereneSeasons.date(level, dayTime) : null;
        return d != null ? d : Calendar.of(dayTime);
    }

    /** The lang key of a month's name: a sub-season's (Early Spring first) where the year is the seasons'. */
    public static String monthKey(int month) {
        return (PRESENT ? "concord.season." : "concord.month.") + month;
    }

    /** Whether a plant sown at a place now would grow as it should: always, without seasons. */
    public static boolean fertile(Level level, BlockPos at, Block plant) {
        return !PRESENT || SereneSeasons.fertile(level, at, plant);
    }
}
