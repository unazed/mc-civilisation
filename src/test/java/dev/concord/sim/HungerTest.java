package dev.concord.sim;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HungerTest {
    private static final Hunger.Params P = new Hunger.Params(16, 8, 10, 0.4, 3, -0.5, 1.5, 10);

    @Test
    void aStandardDayCostsTwoMeals() {
        assertEquals(2, Hunger.perDay(8, 0, 1, 1, P), 1e-9);
        // Eight hours of work is one meal, sixteen free hours another.
        assertEquals(1, Hunger.accrue(0, 8, 0, 0, 1, 1, P), 1e-9);
        assertEquals(1, Hunger.accrue(0, 0, 0, 16, 1, 1, P), 1e-9);
    }

    @Test
    void studyIsLighterAndSkillEasesIt() {
        assertTrue(Hunger.perDay(0, 8, 1, 1, P) < Hunger.perDay(8, 0, 1, 1, P));
        assertEquals(1 / 8.0 / 1.1, Hunger.manualRate(1.25, P), 1e-9);
        assertTrue(Hunger.perDay(8, 0, 1.25, 1, P) < 2);
    }

    @Test
    void overtimeNeedsAThirdMeal() {
        assertEquals(1.5 + 0.75, Hunger.perDay(12, 0, 1, 1, P), 1e-9);
    }

    @Test
    void hungerIsBounded() {
        assertEquals(3, Hunger.accrue(2.9, 24, 0, 0, 1, 1, P), 1e-9);
        assertEquals(-0.5, Hunger.accrue(-2, 0, 0, 0, 1, 1, P), 1e-9);
    }

    @Test
    void servingsRoundToHalves() {
        assertEquals(1, Hunger.servings(1.1, P), 1e-9);
        assertEquals(0.5, Hunger.servings(0.3, P), 1e-9);
        assertEquals(0, Hunger.servings(0.2, P), 1e-9);
        assertEquals(1.5, Hunger.servings(2.6, P), 1e-9);
    }

    @Test
    void fedPassesOneWhenOverindulging() {
        assertEquals(1, Hunger.fed(1, 1), 1e-9);
        assertEquals(0.5, Hunger.fed(0.5, 1), 1e-9);
        assertEquals(1.2, Hunger.fed(2, 1), 1e-9);
    }

    @Test
    void slotsFollowTheTimetable() {
        assertEquals(List.of(6, 14), Hunger.slots(Timetables.mask(6, 14), 6, 18, 10));
        assertEquals(List.of(6, 12, 18), Hunger.slots(Timetables.mask(6, 18), 6, 18, 10));
        assertEquals(List.of(6, 18), Hunger.slots(0, 6, 18, 10));
        // A night shift past midnight.
        assertEquals(List.of(22, 6), Hunger.slots(Timetables.mask(22, 6), 6, 18, 10));
        // Split shift: 06–10 and 14–18 is one span from 06 to 18.
        assertEquals(List.of(6, 12, 18), Hunger.slots(Timetables.mask(6, 10) | Timetables.mask(14, 18), 6, 18, 10));
    }

    @Test
    void sittingsSayWhy() {
        assertEquals(List.of(new Hunger.Sitting(6, "wake"), new Hunger.Sitting(12, "midday"), new Hunger.Sitting(18, "after_work")),
                Hunger.sittings(Timetables.mask(6, 18), 6, 18, 10));
        assertEquals(List.of(new Hunger.Sitting(6, "wake"), new Hunger.Sitting(18, "evening")), Hunger.sittings(0, 6, 18, 10));
    }

    @Test
    void sittingsWithAMealHour() {
        int work = Timetables.mask(6, 18) & ~(1 << 12);
        List<Hunger.Sitting> s = Hunger.sittings(work, 12, 6, 18, 10);
        assertEquals(List.of(new Hunger.Sitting(6, "wake"), new Hunger.Sitting(12, "meal"), new Hunger.Sitting(18, "after_work")), s);
        // No midday sitting even on a long day: the meal hour is it.
        assertEquals(3, Hunger.sittings(Timetables.mask(6, 20) & ~(1 << 13), 13, 6, 18, 10).size());
        // A meal hour on the hour work starts doesn't make two sittings.
        assertEquals(List.of(7, 14), Hunger.slots(Timetables.mask(7, 14), 7, 6, 18, 10));
        // Without work: wake, meal, evening.
        assertEquals(List.of(6, 12, 18), Hunger.slots(0, 12, 6, 18, 10));
        // meal < 0 is the old rule.
        assertEquals(Hunger.slots(Timetables.mask(6, 18), 6, 18, 10), Hunger.slots(Timetables.mask(6, 18), -1, 6, 18, 10));
    }
}
