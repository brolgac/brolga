package java.util.logging;

import java.util.Locale;
import java.util.UnknownFormatConversionException;
import brolga.internal.LogZone;

/**
 * Local date and time fields of an instant, for the {@code %t} conversions of
 * {@link SimpleFormatter}'s format, in the zone {@link LogZone} gives. Only English day and month
 * names ship. The zone's name comes from {@code TimeZone}'s names for the format locale.
 */
final class CivilTime {
    private static final String[] MONTHS = {
        "January", "February", "March", "April", "May", "June", "July", "August", "September",
        "October", "November", "December",
    };
    private static final String[] DAYS = {
        "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday",
    };

    private final LogZone zone;
    private final boolean checkOnly;
    private final long epochSecond;
    private final int nano;
    private final int offsetSeconds;
    private final long year;
    private final int month;
    private final int day;
    private final int dayOfYear;
    private final int dayOfWeek;
    private final int hour;
    private final int minute;
    private final int second;

    /**
     * With {@code checkOnly} the zone's name is left empty, so that a format can be checked
     * without the names a program may not link.
     */
    CivilTime(long epochSecond, int nano, LogZone zone, boolean checkOnly) {
        this.zone = zone;
        this.checkOnly = checkOnly;
        this.epochSecond = epochSecond;
        this.nano = nano;
        offsetSeconds = zone.offsetSeconds(epochSecond);
        long local = epochSecond + offsetSeconds;
        long days = Math.floorDiv(local, 86400);
        int secondOfDay = Math.floorMod(local, 86400);
        hour = secondOfDay / 3600;
        minute = secondOfDay / 60 % 60;
        second = secondOfDay % 60;
        // 1970-01-01 was a Thursday; Monday is 0.
        dayOfWeek = Math.floorMod(days + 3, 7);

        // Days since 1970-01-01 to a proleptic Gregorian date, counting years from March so
        // that the leap day ends each 400-year era.
        long shifted = days + 719468;
        long era = Math.floorDiv(shifted, 146097);
        int dayOfEra = (int) (shifted - era * 146097);
        int yearOfEra = (dayOfEra - dayOfEra / 1460 + dayOfEra / 36524 - dayOfEra / 146096) / 365;
        int dayOfMarchYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100);
        int monthFromMarch = (5 * dayOfMarchYear + 2) / 153;
        day = dayOfMarchYear - (153 * monthFromMarch + 2) / 5 + 1;
        month = monthFromMarch < 10 ? monthFromMarch + 3 : monthFromMarch - 9;
        year = yearOfEra + era * 400 + (month <= 2 ? 1 : 0);
        boolean leap = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0);
        int[] before = { 0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334 };
        dayOfYear = before[month - 1] + day + (leap && month > 2 ? 1 : 0);
    }

    /** The text of the date and time conversion {@code c}, as {@code %tc} would print it. */
    String format(char c) {
        return switch (c) {
            case 'H' -> pad(hour, 2);
            case 'I' -> pad(hour12(), 2);
            case 'k' -> Integer.toString(hour);
            case 'l' -> Integer.toString(hour12());
            case 'M' -> pad(minute, 2);
            case 'S' -> pad(second, 2);
            case 'L' -> pad(nano / 1_000_000, 3);
            case 'N' -> pad(nano, 9);
            case 'p' -> hour < 12 ? "am" : "pm";
            case 'z' -> offset();
            case 's' -> Long.toString(epochSecond);
            case 'Q' -> Long.toString(Math.addExact(Math.multiplyExact(epochSecond, 1000L), nano / 1_000_000));
            case 'B' -> MONTHS[month - 1];
            case 'b', 'h' -> MONTHS[month - 1].substring(0, 3);
            case 'A' -> DAYS[dayOfWeek];
            case 'a' -> DAYS[dayOfWeek].substring(0, 3);
            case 'C' -> pad(Math.floorDiv(year, 100), 2);
            case 'Y' -> pad(year, 4);
            case 'y' -> pad(Math.floorMod(year, 100), 2);
            case 'j' -> pad(dayOfYear, 3);
            case 'm' -> pad(month, 2);
            case 'd' -> pad(day, 2);
            case 'e' -> Integer.toString(day);
            case 'R' -> format('H') + ":" + format('M');
            case 'T' -> format('H') + ":" + format('M') + ":" + format('S');
            case 'r' -> format('I') + ":" + format('M') + ":" + format('S') + " " + format('p').toUpperCase(Locale.ROOT);
            case 'D' -> format('m') + "/" + format('d') + "/" + format('y');
            case 'Z' -> checkOnly ? ""
                    : zone.abbreviation(epochSecond, nano, Locale.getDefault(Locale.Category.FORMAT));
            case 'c' -> format('a') + " " + format('b') + " " + format('d') + " " + format('T') + " "
                    + format('Z') + " " + format('Y');
            case 'F' -> (year > 9999 ? "+" + year : format('Y')) + "-" + format('m') + "-" + format('d');
            default -> throw new UnknownFormatConversionException("t" + c);
        };
    }

    private int hour12() {
        int h = hour % 12;
        return h == 0 ? 12 : h;
    }

    private String offset() {
        int minutes = Math.abs(offsetSeconds) / 60;
        return (offsetSeconds < 0 ? "-" : "+") + pad(minutes / 60, 2) + pad(minutes % 60, 2);
    }

    private static String pad(long value, int width) {
        String digits = Long.toString(Math.abs(value));
        StringBuilder sb = new StringBuilder();
        if (value < 0) {
            sb.append('-');
        }
        for (int i = digits.length(); i < width; i++) {
            sb.append('0');
        }
        return sb.append(digits).toString();
    }
}
