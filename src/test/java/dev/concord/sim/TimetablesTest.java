package dev.concord.sim;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimetablesTest {
    @Test
    void masksAndHours() {
        assertEquals(8, Timetables.hours(Timetables.mask(6, 14)));
        assertTrue(Timetables.covers(Timetables.mask(6, 14), 6));
        assertTrue(!Timetables.covers(Timetables.mask(6, 14), 14));
        assertEquals(8, Timetables.hours(Timetables.mask(22, 6)));
        assertTrue(Timetables.covers(Timetables.mask(22, 6), 23) && Timetables.covers(Timetables.mask(22, 6), 0));
        assertEquals(2, Timetables.hours(Timetables.mask(22, 24)));
    }

    @Test
    void clockHourFromDayTime() {
        assertEquals(6, Timetables.hour(0));
        assertEquals(12, Timetables.hour(6000));
        assertEquals(5, Timetables.hour(23999));
        assertEquals(6, Timetables.hour(24000));
    }

    @Test
    void standardDay() {
        Timetables.Timetable t = Timetables.standard(6, 8);
        assertEquals(Timetables.mask(6, 14) & ~(1 << 12), t.mask()); // the meal hour is never worked
        assertTrue(t.hasJob());
    }

    @Test
    void standardDayStretchesRoundItsMeal() {
        Timetables.Timetable t = Timetables.standard(6, 8, 12);
        assertEquals(new Timetables.Block("job", 6, 15), t.blocks().get(0));
        assertEquals(8, Timetables.hours(t.mask()));
        assertEquals(1 << 12, t.mealMask());
        // A meal outside the work keeps the block as it was.
        Timetables.Timetable late = Timetables.standard(6, 8, 20);
        assertEquals(new Timetables.Block("job", 6, 14), late.blocks().get(0));
        assertEquals(8, Timetables.hours(late.mask()));
    }

    @Test
    void mealHourIsNeverWorked() {
        Timetables.Timetable t = new Timetables.Timetable("x", List.of(new Timetables.Block("farm", 6, 18)), 12);
        assertEquals(Timetables.mask(6, 18) & ~(1 << 12), t.work(t.blocks().get(0)));
        assertEquals(t, t.with(t.blocks()));
        assertEquals(12, t.with(List.of()).meal());
    }

    @Test
    void blockProblems() {
        List<Timetables.Block> farmMorning = List.of(new Timetables.Block("farm", 6, 12));
        assertEquals(null, Timetables.problem(farmMorning, new Timetables.Block("study", 12, 19)));
        assertEquals("overlap", Timetables.problem(farmMorning, new Timetables.Block("study", 11, 19)));
        assertEquals("kind", Timetables.problem(farmMorning, new Timetables.Block("smelt", 12, 19)));
        assertEquals("hours", Timetables.problem(farmMorning, new Timetables.Block("study", 12, 12)));
        // a job can be worked in several stretches a day, as long as they don't overlap
        assertEquals(null, Timetables.problem(List.of(new Timetables.Block("job", 6, 10)), new Timetables.Block("job", 12, 14)));
        assertEquals("overlap", Timetables.problem(List.of(new Timetables.Block("job", 6, 10)), new Timetables.Block("job", 9, 14)));
    }

    private static ShiftAllocation.Place farm(String key, double wanted, int priority) {
        return new ShiftAllocation.Place(key, "farm", priority, 0, wanted, 0, Timetables.mask(6, 18));
    }

    private static ShiftAllocation.Place desk(String key) {
        return new ShiftAllocation.Place(key, "study", 1, 1, 8, 1, Timetables.mask(6, 22));
    }

    @Test
    void shiftsGoWhereTheyHelpMost() {
        var r = ShiftAllocation.assign(List.of(farm("a", 16, 1), farm("b", 16, 2)),
                List.of(new ShiftAllocation.Shift("v", 0, "farm", Timetables.mask(6, 12), 0, null)));
        assertEquals("b", r.placed().get("v#0"));
        assertEquals(6, r.covered().get("b"), 1e-9);
        assertEquals(0, r.covered().get("a"), 1e-9);
    }

    @Test
    void hoursOutsideTheWindowDontCount() {
        var r = ShiftAllocation.assign(List.of(farm("a", 16, 1)),
                List.of(new ShiftAllocation.Shift("v", 0, "farm", Timetables.mask(16, 22), 0, null)));
        assertEquals(2, r.covered().get("a"), 1e-9);
    }

    @Test
    void aDeskSeatsOneAtATime() {
        var r = ShiftAllocation.assign(List.of(desk("d"), desk("e")), List.of(
                new ShiftAllocation.Shift("old", 0, "study", Timetables.mask(12, 20), 0, null),
                new ShiftAllocation.Shift("new", 0, "study", Timetables.mask(14, 18), 5, null)));
        assertEquals("d", r.placed().get("old#0"));
        assertEquals("e", r.placed().get("new#0"));
        var full = ShiftAllocation.assign(List.of(desk("d")), List.of(
                new ShiftAllocation.Shift("old", 0, "study", Timetables.mask(12, 20), 0, null),
                new ShiftAllocation.Shift("new", 0, "study", Timetables.mask(14, 18), 5, null)));
        assertEquals(null, full.placed().get("new#0"));
    }

    @Test
    void aShiftStaysWhileItsWorkplaceStillWantsIt() {
        var r = ShiftAllocation.assign(List.of(farm("a", 16, 1), farm("b", 16, 2)),
                List.of(new ShiftAllocation.Shift("v", 0, "farm", Timetables.mask(6, 12), 0, "a")));
        assertEquals("a", r.placed().get("v#0"));
    }

    @Test
    void extraHoursStillGoSomewhere() {
        var r = ShiftAllocation.assign(List.of(farm("a", 0, 1)),
                List.of(new ShiftAllocation.Shift("v", 0, "farm", Timetables.mask(6, 12), 0, null)));
        assertEquals("a", r.placed().get("v#0"));
    }

    @Test
    void openingsCountWhatsLeft() {
        assertEquals(2, ShiftAllocation.openings(16, 0, 8));
        assertEquals(2, ShiftAllocation.openings(16, 6, 8));
        assertEquals(1, ShiftAllocation.openings(16, 9, 8));
        assertEquals(1, ShiftAllocation.openings(16, 8, 8));
        assertEquals(0, ShiftAllocation.openings(16, 20, 8));
    }

    @Test
    void daysOfTheWeekStartAtSix() {
        assertEquals(0, Timetables.day(0));       // 06:00 on the first day
        assertEquals(0, Timetables.day(23999));   // 05:59 the next morning is still that day
        assertEquals(1, Timetables.day(24000));
        assertEquals(6, Timetables.day(6 * 24000L + 18000));
        assertEquals(0, Timetables.day(7 * 24000L));
        assertEquals(6, Timetables.day(-1));
    }

    @Test
    void aWeekKeepsItsDaysApart() {
        Timetables.Timetable work = new Timetables.Timetable("w", List.of(new Timetables.Block("job", 9, 18)), 12);
        Timetables.Week week = Timetables.Week.of(work);
        assertEquals(7, week.days().size());
        assertTrue(week.hasJob());
        Timetables.Week off = week.with(6, work.with(List.of()));
        assertEquals(List.of(), off.day(6).blocks());
        assertEquals(work, off.day(5));
        assertEquals(off.day(6), off.day(13));    // days wrap
        assertEquals(off.day(6), off.day(-1));
        assertTrue(off.hasJob());
        Timetables.Week free = week;
        for (int d = 0; d < Timetables.DAYS; d++) free = free.with(d, work.with(List.of()));
        assertTrue(!free.hasJob());
        Timetables.Week renamed = off.named("x");
        assertEquals("x", renamed.name());
        assertEquals("x", renamed.day(3).name());
        assertEquals(work.blocks(), renamed.day(3).blocks());
        // A day put into a week takes the week's name.
        assertEquals("w", week.with(2, new Timetables.Timetable("other", List.of(), 7)).day(2).name());
        assertEquals(7, week.with(2, new Timetables.Timetable("other", List.of(), 7)).day(2).meal());
    }

    @Test
    void slotsAreApartByDay() {
        assertEquals(0, Timetables.slot(0, 0));
        assertEquals(3, Timetables.slot(0, 3));
        assertEquals(603, Timetables.slot(6, 3));
        assertEquals(Timetables.slot(1, 2), Timetables.slot(8, 2));
    }

    /** A shopkeeper's day: later than the rest's, as many hours, and never into the night. */
    @Test
    void aLaterWeekWorksAsManyHours() {
        Timetables.Week week = Timetables.Week.of(Timetables.standard(9, 8, 12));
        Timetables.Week late = Timetables.later(week, 4, 22);
        Timetables.Block b = late.day(0).blocks().get(0);
        assertEquals(13, b.start());
        assertEquals(Timetables.hours(week.day(0).work(week.day(0).blocks().get(0))), Timetables.hours(late.day(0).work(b)));
        assertTrue(Timetables.later(week, 12, 22).day(0).blocks().get(0).end() <= 22);
    }
}
