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
}
