package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.entity.ConcordVillager;
import dev.concord.sim.Fatigue;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Pose;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Sleep, which is what takes fatigue off. Villagers rest in their bed hours (bedHour to wakeHour)
 * when they aren't on shift: work comes first. By day too (a nap) while their fatigue is past the
 * threshold and they've nothing on: off shift,
 * and not at a sitting hour. Each whole block of sleepHours asleep in one stretch takes
 * restPerSleep off; waking starts the count again. A bed or the bare ground rests them the same (the
 * owner's call: what sleeping rough costs is housing, in loyalty). A body counts while it's lying
 * down; a villager without one (or stranded) counts whenever they'd rest.
 */
public final class Sleep {
    private Sleep() {
    }

    /** Hours asleep in each villager's current stretch. */
    private static final Map<UUID, Double> STRETCH = new HashMap<>();

    /**
     * Whether a villager should be resting now: off shift, and in bed hours, or by day (not at a
     * sitting) while tired: someone who works nights sleeps by day until rested, anyone else naps
     * while past the threshold.
     */
    public static boolean wantsRest(ServerLevel level, ConcordData data, VillagerRecord v) {
        if (Shifts.workingAt(level, v) != null) return false;
        if (ConcordConfig.bedtime(Shifts.hour(level))) return true;
        double until = worksNights(data, v) ? 0 : ConcordConfig.FATIGUE_THRESHOLD.get();
        if (v.fatigue() <= until) return false;
        return !Economy.slots(data, v).contains(Shifts.hour(level));
    }

    /** Whether today's or yesterday's day of their week has them working any of the night's antisocial hours. */
    private static boolean worksNights(ConcordData data, VillagerRecord v) {
        int mask = Economy.workMask(data, v) | Economy.workMask(data, v, Shifts.yesterday(data, v));
        for (int h = 0; h < 24; h++) if ((mask >> h & 1) != 0 && ConcordConfig.antisocial(h)) return true;
        return false;
    }

    /** Whether a villager is asleep right now. */
    public static boolean asleep(ServerLevel level, ConcordData data, VillagerRecord v) {
        return rate(level, data, v) > 0;
    }

    /** Whether a villager is asleep right now (1) or not (0): in a bed or lying rough, it rests them the same. */
    private static double rate(ServerLevel level, ConcordData data, VillagerRecord v) {
        boolean body = v.entity() != null && !Stranded.is(v.id()) && level.getEntity(v.entity()) instanceof ConcordVillager;
        if (body) {
            ConcordVillager c = (ConcordVillager) level.getEntity(v.entity());
            return c.isSleeping() || c.hasPose(Pose.SLEEPING) ? 1 : 0; // in a bed, or lying down where they are
        }
        return wantsRest(level, data, v) ? 1 : 0;
    }

    /** Every pass (100 ticks): each villager's sleep counts on, and whole blocks of it take fatigue off. */
    public static void tick(ServerLevel level, ConcordData data, Settlement s) {
        double block = ConcordConfig.SLEEP_HOURS.get(), per = ConcordConfig.SLEEP_REST.get();
        for (VillagerRecord v : data.villagersOf(s)) {
            double r = rate(level, data, v);
            if (r <= 0) {
                STRETCH.remove(v.id()); // awake: only whole blocks in one stretch count
                continue;
            }
            double before = STRETCH.getOrDefault(v.id(), 0.0), after = before + dev.concord.TickSchedule.PASS_TICKS / 1000.0;
            STRETCH.put(v.id(), after);
            int blocks = Fatigue.blocksSlept(before, after, block);
            if (blocks > 0) data.setAwake(v, 0); // slept: the next shift starts fresh
            double rest = ConcordConfig.bedtime(Shifts.hour(level)) ? per : per * ConcordConfig.DAY_SLEEP.get(); // sleep out of bed hours rests less
            if (blocks > 0 && v.fatigue() > 0) data.rested(v, Fatigue.afterSleep(v.fatigue(), blocks, rest));
        }
    }
}
