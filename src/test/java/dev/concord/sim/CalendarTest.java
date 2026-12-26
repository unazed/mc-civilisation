package dev.concord.sim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CalendarTest {
    private static final long DAY = 24000L;

    @Test
    void theFirstDayIsMondayTheFirst() {
        assertEquals(new Calendar.Date(0, 1, 0, 1), Calendar.of(0));
        assertEquals(new Calendar.Date(0, 1, 0, 1), Calendar.of(DAY - 1)); // 05:59 the next morning
        assertEquals(new Calendar.Date(1, 2, 0, 1), Calendar.of(DAY));
    }

    @Test
    void monthsAreFourWeeksAndYearsTwelveMonths() {
        assertEquals(new Calendar.Date(6, 28, 0, 1), Calendar.of(27 * DAY));
        assertEquals(new Calendar.Date(0, 1, 1, 1), Calendar.of(28 * DAY));
        assertEquals(new Calendar.Date(6, 28, 11, 1), Calendar.of(335 * DAY + 5000));
        assertEquals(new Calendar.Date(0, 1, 0, 2), Calendar.of(336 * DAY));
        assertEquals(336, Calendar.YEAR_DAYS);
    }

    @Test
    void theWeekdayAgreesWithTimetables() {
        for (long d = 0; d < 800; d += 37) assertEquals(Timetables.day(d * DAY), Calendar.of(d * DAY).weekday());
    }

    @Test
    void aSeasonsYearGivesItsOwnMonthsAndTurnsTheYearWhenItDoes() {
        // Eight-day months, twelve of them: a 96-day year that began with the world.
        assertEquals(new Calendar.Date(0, 1, 0, 1), Calendar.seasonal(0, 0, 0, 8, 12));
        assertEquals(new Calendar.Date(1, 2, 1, 1), Calendar.seasonal(9, 1, 9, 8, 12));
        assertEquals(new Calendar.Date(4, 8, 11, 1), Calendar.seasonal(95, 4, 95, 8, 12));
        assertEquals(new Calendar.Date(5, 1, 0, 2), Calendar.seasonal(96, 5, 0, 8, 12));
        // A year set forward ten days by hand: the year still turns when its year does, not ten days late.
        assertEquals(new Calendar.Date(1, 8, 11, 1), Calendar.seasonal(85, 1, 95, 8, 12));
        assertEquals(new Calendar.Date(2, 1, 0, 2), Calendar.seasonal(86, 2, 0, 8, 12));
    }

    @Test
    void aDayBackInASeasonsYearIsInTheYearBefore() {
        // Today's the first of year 2; what happened a day and a month ago is counted back from it (Seasons.date).
        assertEquals(new Calendar.Date(4, 8, 11, 1), Calendar.seasonal(95, 4, -1, 8, 12));
        assertEquals(new Calendar.Date(4, 1, 11, 1), Calendar.seasonal(88, 4, -8, 8, 12));
    }
}
