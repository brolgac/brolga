package java.util;

/**
 * The arithmetic of Date's deprecated fields and of GregorianCalendar: Gregorian from a cutover day
 * and Julian before, with astronomical years (year 0 is 1 BC). Date's cutover is 1582-10-15; a
 * GregorianCalendar may also use Long.MIN_VALUE (always Gregorian) or Long.MAX_VALUE (always
 * Julian). The rules come from probes of the JDK's Date and GregorianCalendar
 * (tests/fixtures/UtilDates.java, UtilCalendars.java). Day counts are days since 1970-01-01, found
 * by counting years from March so that the leap day ends each cycle.
 */
final class LegacyCalendar {
    static final long DAY = 86_400_000L;

    /** 1582-10-15, the first Gregorian day. */
    static final long CUTOVER = -141_427L;

    private LegacyCalendar() {
    }

    /** Local milliseconds for Date's lenient fields, with the month counted from 0. */
    static long localMillis(long year, long month, long day, long hours, long minutes, long seconds, long millis) {
        return localMillis(year, month, day, hours * 3_600_000L + minutes * 60_000L + seconds * 1000L + millis, CUTOVER);
    }

    /**
     * Local milliseconds for a lenient date and a time of day in milliseconds. The time of day
     * carries into the day before the calendar is chosen.
     */
    static long localMillis(long year, long month, long day, long time, long cutover) {
        return day(year, month, day + Math.floorDiv(time, DAY), cutover) * DAY + Math.floorMod(time, DAY);
    }

    /**
     * The day of lenient fields, the month counted from 0. Each field's overflow carries into the
     * next larger one. The day is Gregorian when that reading falls on or after the cutover and
     * Julian otherwise.
     */
    static long day(long year, long month, long dayOfMonth, long cutover) {
        long y = year + Math.floorDiv(month, 12L);
        int m = (int) Math.floorMod(month, 12L) + 1;
        long epochDay = gregorianDay(y, m) + dayOfMonth - 1;
        return epochDay < cutover ? julianDay(y, m) + dayOfMonth - 1 : epochDay;
    }

    /** The astronomical year, the month from 0 and the day of the month of a day. */
    static long[] fields(long epochDay) {
        return fields(epochDay, CUTOVER);
    }

    static long[] fields(long epochDay, long cutover) {
        return epochDay >= cutover ? gregorianFields(epochDay) : julianFields(epochDay);
    }

    /** The day of the week, 1 being Sunday. */
    static int dayOfWeek(long epochDay) {
        return (int) Math.floorMod(epochDay + 4, 7L) + 1;
    }

    /**
     * The week of a period that holds a day, weeks starting on {@code firstDay}. Week 1 is the
     * first week with at least {@code minimalDays} days of the period; days before it are in week
     * 0. Weeks count days, so the days a cutover skips take no room.
     */
    static int week(long periodStart, long epochDay, int firstDay, int minimalDays) {
        return (int) Math.floorDiv(epochDay - weekStart(periodStart, 1, firstDay, minimalDays), 7L) + 1;
    }

    /** The first day of a week of a period, as {@link #week} counts them. */
    static long weekStart(long periodStart, long week, int firstDay, int minimalDays) {
        int lead = Math.floorMod(dayOfWeek(periodStart) - firstDay, 7);
        return periodStart - lead + (7 - lead >= minimalDays ? 0 : 7) + (week - 1) * 7;
    }

    /** The first day of a Gregorian month, the month counted from 1. */
    static long gregorianDay(long year, int month) {
        long y = month <= 2 ? year - 1 : year;
        long era = Math.floorDiv(y, 400L);
        long yearOfEra = y - era * 400;
        long dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfMarchYear(month);
        return era * 146_097 + dayOfEra - 719_468;
    }

    /** The first day of a Julian month, the month counted from 1. */
    static long julianDay(long year, int month) {
        long y = month <= 2 ? year - 1 : year;
        long era = Math.floorDiv(y, 4L);
        return era * 1461 + (y - era * 4) * 365 + dayOfMarchYear(month) - 719_470;
    }

    static int gregorianMonthLength(long year, int month) {
        return switch (month) {
            case 1 -> year % 4 == 0 && (year % 100 != 0 || year % 400 == 0) ? 29 : 28;
            case 3, 5, 8, 10 -> 30;
            default -> 31;
        };
    }

    /** Days from 1 March to the first of {@code month}, counted from 1. */
    private static int dayOfMarchYear(int month) {
        return (153 * (month > 2 ? month - 3 : month + 9) + 2) / 5;
    }

    private static long[] gregorianFields(long epochDay) {
        long shifted = epochDay + 719_468;
        long era = Math.floorDiv(shifted, 146_097L);
        long dayOfEra = shifted - era * 146_097;
        long yearOfEra = (dayOfEra - dayOfEra / 1460 + dayOfEra / 36_524 - dayOfEra / 146_096) / 365;
        long dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100);
        return marchYearFields(yearOfEra + era * 400, dayOfYear);
    }

    private static long[] julianFields(long epochDay) {
        long shifted = epochDay + 719_470;
        long era = Math.floorDiv(shifted, 1461L);
        long dayOfEra = shifted - era * 1461;
        long yearOfEra = (dayOfEra - dayOfEra / 1460) / 365;
        return marchYearFields(yearOfEra + era * 4, dayOfEra - 365 * yearOfEra);
    }

    /** The fields of a day given as a year counted from March and a day of that year. */
    private static long[] marchYearFields(long marchYear, long dayOfYear) {
        int monthFromMarch = (int) ((5 * dayOfYear + 2) / 153);
        long day = dayOfYear - (153 * monthFromMarch + 2) / 5 + 1;
        int month = monthFromMarch < 10 ? monthFromMarch + 2 : monthFromMarch - 10;
        return new long[] {marchYear + (month < 2 ? 1 : 0), month, day};
    }
}
