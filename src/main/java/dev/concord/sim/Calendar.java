package dev.concord.sim;

/**
 * The calendar: days make weeks (Timetables.DAYS), four weeks a month and twelve months a year.
 * A day starts at 06:00 (day time 0), as timetables' days do; the first day is Monday the 1st of
 * the first month of year 1. Plain Java, unit tested.
 */
public final class Calendar {
    public static final int MONTH_DAYS = 4 * Timetables.DAYS, MONTHS = 12, YEAR_DAYS = MONTH_DAYS * MONTHS;

    /** weekday 0 to 6 (Monday first), day of the month from 1, month 0 to 11, year from 1. */
    public record Date(int weekday, int day, int month, int year) {
    }

    private Calendar() {
    }

    /** Whole days since the first, from a level's day time. */
    public static long days(long dayTime) {
        return Math.floorDiv(dayTime, 24000L);
    }

    public static Date of(long dayTime) {
        long d = days(dayTime);
        int inYear = (int) Math.floorMod(d, (long) YEAR_DAYS);
        return new Date(Timetables.day(dayTime), inYear % MONTH_DAYS + 1, inYear / MONTH_DAYS,
                (int) Math.floorDiv(d, (long) YEAR_DAYS) + 1);
    }
}
