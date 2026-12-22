package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Techs;
import dev.concord.sim.Timetables;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * When villagers work, and where. A villager keeps the standard week (every day one job block of
 * baselineHours from standardStart, until a colony with Timekeeping changes its own), or their job's where it has its own, unless their
 * colony has put them on one of its timetables, a week of days each. A block's hours only count inside its workplace's window
 * (its profession's working hours: farms by day, desks into the evening, workshops and mines at any hour).
 * What they do now is today's day of their week; a day off leaves their workplaces short.
 */
public final class Shifts {
    private Shifts() {
    }

    public static Timetables.Timetable standard() {
        return Timetables.standard(ConcordConfig.DAY_START.get(), ConcordConfig.FATIGUE_BASELINE.get(), ConcordConfig.MEAL_HOUR.get());
    }

    /** The day of the week it is (0 to 6, from 06:00): kept by TickSchedule every tick, for code without a level. */
    private static volatile int today;

    public static int today() {
        return today;
    }

    /** The overworld's day time, as of this tick. */
    private static volatile long dayTime;

    public static long dayTime() {
        return dayTime;
    }

    public static void today(ServerLevel overworld) {
        dayTime = overworld.getDayTime();
        today = Timetables.day(dayTime);
    }

    public static Timetables.Week standardWeek() {
        return Timetables.Week.of(standard());
    }

    public static boolean timekeeping(Colony c) {
        return c.research().isDone(Techs.TIMEKEEPING.id());
    }

    /** A colony's standard week: the chief's own once they keep time and have changed it, else the config's. */
    public static Timetables.Week standardOf(Colony c) {
        return timekeeping(c) ? c.standard().orElseGet(Shifts::standardWeek) : standardWeek();
    }

    /** How many hours later than the rest's a shopkeeper's standard day starts, so the market's open once they knock off. */
    private static final int SHOP_LATER = 4;

    /** The last standard week made later, and what of (a week's asked for on every look at a shift). */
    private record Late(Timetables.Week of, int until, Timetables.Week week) {
    }

    private static volatile Late late;

    /** The standard week as shopkeepers keep it. */
    private static Timetables.Week shopWeek(Timetables.Week standard) {
        int until = Math.min(dev.concord.sim.Professions.SHOPKEEPER.to(), ConcordConfig.BED_HOUR.get() == 0 ? 24 : ConcordConfig.BED_HOUR.get());
        Late l = late;
        if (l == null || l.until() != until || !l.of().equals(standard)) late = l = new Late(standard, until, Timetables.later(standard, SHOP_LATER, until));
        return l.week();
    }

    /** A job's week: the chief's own for it, else the standard one (a shopkeeper's is later in the day). */
    public static Timetables.Week jobWeek(Colony c, dev.concord.sim.Professions.Profession job) {
        Timetables.Week own = timekeeping(c) ? c.jobWeek(job.id()) : null;
        return own != null ? own : byDefault(job, standardOf(c));
    }

    /** Whether a job's hours aren't simply the standard week's. */
    public static boolean ownHours(Colony c, dev.concord.sim.Professions.Profession job) {
        return job == dev.concord.sim.Professions.SHOPKEEPER || timekeeping(c) && c.jobWeek(job.id()) != null;
    }

    private static Timetables.Week byDefault(dev.concord.sim.Professions.Profession job, Timetables.Week standard) {
        return job == dev.concord.sim.Professions.SHOPKEEPER ? shopWeek(standard) : standard;
    }

    /** The week they keep: the timetable they've been put on, else their job's, else the standard one. */
    public static Timetables.Week week(ConcordData data, VillagerRecord v) {
        Optional<Colony> c = data.settlement(v.settlementId()).flatMap(s -> data.colony(s.colonyId()));
        if (c.isPresent() && timekeeping(c.get()) && !v.timetable().isEmpty()) {
            Optional<Timetables.Week> own = c.get().timetable(v.timetable());
            if (own.isPresent()) return own.get();
        }
        dev.concord.sim.Professions.Profession job = Jobs.known(v.settlementId(), v.workplace());
        if (c.isEmpty()) return byDefault(job, standardWeek());
        return job == null ? standardOf(c.get()) : jobWeek(c.get(), job);
    }

    /** Today's day of their week. */
    public static Timetables.Timetable of(ConcordData data, VillagerRecord v) {
        return week(data, v).day(today);
    }

    /** The day before today's of their week. */
    public static Timetables.Timetable yesterday(ConcordData data, VillagerRecord v) {
        return week(data, v).day(today - 1);
    }

    /** The hours a workplace can be worked: its profession's window. */
    public static int window(ServerLevel level, BlockPos pos) {
        return ConcordConfig.window(Jobs.professionAt(level, pos));
    }

    public static int hour(ServerLevel level) {
        return Timetables.hour(level.getDayTime());
    }

    /** Where block i of a day of their week sends this villager, or null. */
    public static BlockPos place(VillagerRecord v, Timetables.Block b, int day, int i) {
        return b.kind().equals(Timetables.JOB) ? v.workplace() : v.shiftPlace(Timetables.slot(day, i));
    }

    /** Where they're working right now, or null if they're off. */
    public static BlockPos workingAt(ServerLevel level, VillagerRecord v) {
        return workingAt(level, v, hour(level));
    }

    /** Where they'd be working at this clock hour today, or null if they'd be off. */
    public static BlockPos workingAt(ServerLevel level, VillagerRecord v, int hour) {
        ConcordData data = ConcordData.get(level.getServer());
        Timetables.Timetable t = of(data, v);
        List<Timetables.Block> blocks = t.blocks();
        for (int i = 0; i < blocks.size(); i++) {
            Timetables.Block b = blocks.get(i);
            if (!Timetables.covers(t.work(b), hour)) continue;
            BlockPos p = place(v, b, today, i);
            if (p != null && level.isLoaded(p) && Timetables.covers(window(level, p), hour)) return p;
        }
        return null;
    }

    /** Hours today their timetable puts them at this workplace (inside its window). */
    public static int hoursAt(ServerLevel level, ConcordData data, VillagerRecord v, BlockPos pos) {
        int mask = 0;
        Timetables.Timetable t = of(data, v);
        List<Timetables.Block> blocks = t.blocks();
        for (int i = 0; i < blocks.size(); i++) {
            if (pos.equals(place(v, blocks.get(i), today, i))) mask |= t.work(blocks.get(i));
        }
        return Timetables.hours(mask & window(level, pos));
    }

    /** Every workplace they're down for in their week: their job first, then today's, then the other days'. */
    public static List<BlockPos> placesOf(ConcordData data, VillagerRecord v) {
        Timetables.Week w = week(data, v);
        List<BlockPos> out = new ArrayList<>();
        if (w.hasJob() && v.workplace() != null) out.add(v.workplace());
        for (int d = 0; d < Timetables.DAYS; d++) add(out, v, w, today + d);
        return out;
    }

    /** The workplaces today's day sends them to, in its blocks' order. */
    public static List<BlockPos> placesToday(ConcordData data, VillagerRecord v) {
        List<BlockPos> out = new ArrayList<>();
        add(out, v, week(data, v), today);
        return out;
    }

    private static void add(List<BlockPos> out, VillagerRecord v, Timetables.Week w, int day) {
        List<Timetables.Block> blocks = w.day(day).blocks();
        for (int i = 0; i < blocks.size(); i++) {
            BlockPos p = place(v, blocks.get(i), Math.floorMod(day, Timetables.DAYS), i);
            if (p != null && !out.contains(p)) out.add(p);
        }
    }

    public static boolean employed(ConcordData data, VillagerRecord v) {
        return !placesOf(data, v).isEmpty();
    }

    /** The farm they're working now, else the first farm they're down for, or null. */
    public static BlockPos farmOf(ServerLevel level, ConcordData data, VillagerRecord v) {
        BlockPos now = workingAt(level, v);
        if (now != null && Farms.isFarm(level, now)) return now;
        for (BlockPos p : placesOf(data, v)) if (level.isLoaded(p) && Farms.isFarm(level, p)) return p;
        return null;
    }
}
