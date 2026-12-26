package dev.concord.compat;

import dev.concord.sim.Calendar;
import dev.concord.sim.Timetables;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import sereneseasons.api.season.ISeasonState;
import sereneseasons.api.season.SeasonHelper;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Serene Seasons, asked. Only {@link Seasons} names this class, and only when the mod is loaded.
 * Its season state is its API; whether a crop is fertile isn't (init.ModFertility), so that's
 * found by name, and if a later version has moved it everything counts as fertile (said once in
 * the log) and the mod's own slowing of what's out of season still stands.
 */
final class SereneSeasons {
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    /** Glass that makes what's under it fertile all year (the mod looks 16 blocks up). */
    private static final TagKey<Block> GREENHOUSE = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("sereneseasons", "greenhouse_glass"));
    private static final int GREENHOUSE_REACH = 16;
    private static final MethodHandle FERTILE = fertility();

    private SereneSeasons() {
    }

    private static MethodHandle fertility() {
        try {
            return MethodHandles.publicLookup().findStatic(Class.forName("sereneseasons.init.ModFertility"), "isCropFertile",
                    MethodType.methodType(boolean.class, String.class, Level.class, BlockPos.class));
        } catch (ReflectiveOperationException | LinkageError e) {
            LOGGER.warn("Serene Seasons is here but its crop fertility couldn't be found: villagers will sow in any season", e);
            return null;
        }
    }

    /** The date at a day time by the seasons' year, or null where they don't say (a dimension without them). */
    static Calendar.Date date(Level level, long dayTime) {
        ISeasonState st = SeasonHelper.getSeasonState(level);
        if (st == null || st.getDayDuration() <= 0 || st.getSubSeasonDuration() <= 0 || st.getCycleDuration() <= 0) return null;
        // The seasons only say what today is: another day is that many days off it.
        long day = Calendar.days(dayTime), off = day - Calendar.days(level.getDayTime());
        return Calendar.seasonal(day, Timetables.day(dayTime), (int) (st.getSeasonCycleTicks() / st.getDayDuration() + off),
                Math.max(1, st.getSubSeasonDuration() / st.getDayDuration()), Calendar.MONTHS);
    }

    static boolean fertile(Level level, BlockPos at, Block plant) {
        if (FERTILE == null) return true;
        try {
            if ((boolean) FERTILE.invoke(BuiltInRegistries.BLOCK.getKey(plant).toString(), level, at)) return true;
        } catch (Throwable e) {
            return true;
        }
        for (int i = 1; i <= GREENHOUSE_REACH; i++) if (level.getBlockState(at.above(i)).is(GREENHOUSE)) return true;
        return false;
    }
}
