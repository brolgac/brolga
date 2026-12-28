package brolga.internal;

/**
 * The proleptic Gregorian date of a day, days counted from 1970-01-01, with astronomical years
 * (year 0 is 1 BC). It holds for every day number up to {@code Long.MAX_VALUE - 719_468}, far past
 * the seconds a {@code long} can hold.
 */
public final class CivilDate {
    private CivilDate() {
    }

    /** The year, the month from 1 and the day of the month of a day. */
    public static long[] ofEpochDay(long epochDay) {
        // Years are counted from March, so that a leap day ends its year and each cycle.
        // 719_468 days lie between 0000-03-01 and 1970-01-01.
        long shifted = epochDay + 719_468;
        // The calendar repeats every 400 years: 146_097 days, an era.
        long era = Math.floorDiv(shifted, 146_097L);
        int dayOfEra = (int) (shifted - era * 146_097);
        // Take out the leap days before dividing by the 365 days of a year: one every 4 years
        // (1_460 days), but none every 100 (36_524 days), and one on the era's last day (146_096).
        int yearOfEra = (dayOfEra - dayOfEra / 1460 + dayOfEra / 36_524 - dayOfEra / 146_096) / 365;
        int dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100);
        // From March, each 5 months have 153 days, as 31, 30, 31, 30, 31. Adding 2 rounds each
        // month's first day to where it is.
        int monthFromMarch = (5 * dayOfYear + 2) / 153;
        int day = dayOfYear - (153 * monthFromMarch + 2) / 5 + 1;
        // March is month 3; January and February belong to the next calendar year.
        int month = monthFromMarch < 10 ? monthFromMarch + 3 : monthFromMarch - 9;
        return new long[] {yearOfEra + era * 400 + (month <= 2 ? 1 : 0), month, day};
    }
}
