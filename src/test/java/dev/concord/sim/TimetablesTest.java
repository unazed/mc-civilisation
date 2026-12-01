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
        assertEquals("kind", Timetables.problem(farmMorning, new Timetables.Block("mine", 12, 19)));
        assertEquals("hours", Timetables.problem(farmMorning, new Timetables.Block("study", 12, 12)));
        assertEquals("two_jobs", Timetables.problem(List.of(new Timetables.Block("job", 6, 10)), new Timetables.Block("job", 12, 14)));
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
}
