package java.util;

import java.io.Serializable;
import java.text.DateFormat;
import java.text.Format;
import java.time.Instant;

/**
 * An instant, in milliseconds since 1970-01-01T00:00Z. The deprecated field methods,
 * {@link #toString} and {@link #getTimezoneOffset} read it in the default time zone and in
 * {@link LegacyCalendar}. Years are astronomical going in, through the constructors and
 * {@link #setYear}, and era years coming out, through {@link #getYear} and the strings, as on the
 * JDK by probe (tests/fixtures/UtilDates.java). {@code toLocaleString} is not here.
 */
public class Date implements Serializable, Cloneable, Comparable<Date> {
    private static final String[] DAYS = {"Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"};
    private static final String[] MONTHS = {
        "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
    };

    /** Stands for a field {@link #parse} has not read. */
    private static final int UNSET = Integer.MIN_VALUE;

    private long time;

    public Date() {
        this(System.currentTimeMillis());
    }

    public Date(long date) {
        time = date;
    }

    @Deprecated
    public Date(int year, int month, int date) {
        this(year, month, date, 0, 0, 0);
    }

    @Deprecated
    public Date(int year, int month, int date, int hrs, int min) {
        this(year, month, date, hrs, min, 0);
    }

    @Deprecated
    public Date(int year, int month, int date, int hrs, int min, int sec) {
        time = TimeZone.defaultRef().localToUtc(LegacyCalendar.localMillis(year + 1900L, month, date, hrs, min, sec, 0));
    }

    /** Reads the time as {@link #parse} does. */
    @Deprecated
    public Date(String s) {
        this(parse(s));
    }

    @Override
    public Object clone() {
        try {
            return super.clone();
        } catch (CloneNotSupportedException e) {
            throw new InternalError(e);
        }
    }

    /**
     * The milliseconds of a date and time in the syntax the JDK's Javadoc describes, left to right.
     * A number is a year, an hour, a minute, a second, a month, a day of the month or a zone offset
     * by what follows it and what has been read. A word is a month or weekday name (two letters
     * or more, a prefix of the name, the later month where two start alike), {@code am},
     * {@code pm}, or a zone name. Text in parentheses is skipped. Any other character that the
     * Javadoc does not allow, or a date it cannot complete, is an IllegalArgumentException.
     */
    @Deprecated
    public static long parse(String s) {
        if (s == null) {
            throw malformed();
        }
        int year = UNSET;
        int month = UNSET;
        int day = UNSET;
        int hour = UNSET;
        int minute = UNSET;
        int second = UNSET;
        // Minutes west of UTC; UNSET means the local zone.
        int zone = UNSET;
        char sign = 0;
        int length = s.length();
        int i = 0;
        while (i < length) {
            char c = s.charAt(i);
            if (c == '(') {
                int depth = 1;
                for (i++; i < length && depth > 0; i++) {
                    depth += s.charAt(i) == '(' ? 1 : s.charAt(i) == ')' ? -1 : 0;
                }
            } else if (isSpace(c) || c == ',' || c == ':' || c == '/') {
                i++;
            } else if (c == '+' || c == '-') {
                sign = c;
                i++;
            } else if (c >= '0' && c <= '9') {
                int end = i;
                long number = 0;
                while (end < length && s.charAt(end) >= '0' && s.charAt(end) <= '9') {
                    number = Math.min(number * 10 + (s.charAt(end) - '0'), Integer.MAX_VALUE);
                    end++;
                }
                int value = (int) number;
                char after = end < length ? s.charAt(end) : 0;
                boolean atEnd = end == length;
                boolean spaced = atEnd || isSpace(after) || after == ',' || after == '/';
                if (sign != 0 && (sign == '+' || year != UNSET)) {
                    if (zone != UNSET && zone != 0) {
                        throw malformed();
                    }
                    int minutes = value < 24 ? value * 60 : value / 100 * 60 + value % 100;
                    zone = sign == '-' ? minutes : -minutes;
                } else if (year == UNSET && spaced && (value >= 70 || month != UNSET && day != UNSET
                        && !(minute != UNSET && second == UNSET))) {
                    year = value;
                } else if (after == ':') {
                    if (hour == UNSET) {
                        hour = value;
                    } else if (minute == UNSET) {
                        minute = value;
                    } else {
                        throw malformed();
                    }
                } else if (after == '/') {
                    if (month == UNSET) {
                        month = value - 1;
                    } else if (day == UNSET) {
                        day = value;
                    } else {
                        throw malformed();
                    }
                } else if (atEnd || isSpace(after) || after == ',' || after == '-') {
                    if (hour != UNSET && minute == UNSET) {
                        minute = value;
                    } else if (minute != UNSET && second == UNSET) {
                        second = value;
                    } else if (day == UNSET) {
                        day = value;
                    } else {
                        throw malformed();
                    }
                } else {
                    throw malformed();
                }
                sign = 0;
                i = end;
            } else if (isAsciiLetter(c)) {
                int end = i;
                while (end < length && isAsciiLetter(s.charAt(end))) {
                    end++;
                }
                String word = s.substring(i, end).toLowerCase(Locale.ROOT);
                i = end;
                sign = 0;
                if (word.equals("am") || word.equals("pm")) {
                    if (hour < 1 || hour > 12) {
                        throw malformed();
                    }
                    hour = word.equals("am") ? hour % 12 : hour % 12 + 12;
                } else if (word.length() >= 2 && namesPrefix(WEEKDAYS, word) >= 0) {
                    continue;
                } else if (word.length() >= 2 && namesPrefix(MONTH_NAMES, word) >= 0) {
                    if (month != UNSET) {
                        throw malformed();
                    }
                    month = namesPrefix(MONTH_NAMES, word);
                } else {
                    int minutesWest = zoneWest(word);
                    if (zone != UNSET) {
                        throw malformed();
                    }
                    zone = minutesWest;
                }
            } else {
                throw malformed();
            }
        }
        if (year == UNSET || month == UNSET || day == UNSET) {
            throw malformed();
        }
        if (year < 100) {
            year += centuryOfAbbreviatedYears(year);
        }
        int h = hour == UNSET ? 0 : hour;
        int m = minute == UNSET ? 0 : minute;
        int sec = second == UNSET ? 0 : second;
        // The calendar is picked by year, so every day of 1582 is Gregorian and every day of 1581 is Julian.
        long cutover = year >= 1582 ? Long.MIN_VALUE : LegacyCalendar.CUTOVER;
        long local = LegacyCalendar.localMillis(year, month, day, h * 3_600_000L + m * 60_000L + sec * 1000L, cutover);
        return zone == UNSET ? TimeZone.defaultRef().localToUtc(local) : local + zone * 60_000L;
    }

    private static final String[] WEEKDAYS = {"sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday"};
    private static final String[] MONTH_NAMES = {
        "january", "february", "march", "april", "may", "june", "july", "august", "september", "october",
        "november", "december",
    };

    private static IllegalArgumentException malformed() {
        return new IllegalArgumentException();
    }

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\f' || c == 0x0B;
    }

    private static boolean isAsciiLetter(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
    }

    /** The last name that starts with {@code word}, or -1. */
    private static int namesPrefix(String[] names, String word) {
        for (int i = names.length - 1; i >= 0; i--) {
            if (names[i].startsWith(word)) {
                return i;
            }
        }
        return -1;
    }

    /** Minutes west of UTC for a zone word. */
    private static int zoneWest(String word) {
        return switch (word) {
            case "gmt", "ut", "utc" -> 0;
            case "est" -> 300;
            case "edt", "cst" -> word.equals("edt") ? 240 : 360;
            case "cdt", "mst" -> word.equals("cdt") ? 300 : 420;
            case "mdt" -> 360;
            case "pst" -> 480;
            case "pdt" -> 420;
            default -> throw malformed();
        };
    }

    /**
     * The century to add to a year below 100: the one in which it falls within 80 years before and
     * 19 years after the current year.
     */
    private static int centuryOfAbbreviatedYears(int year) {
        long currentYear = LegacyCalendar.fields(Math.floorDiv(System.currentTimeMillis(), LegacyCalendar.DAY))[0];
        long earliest = currentYear - 80;
        long century = Math.floorDiv(earliest, 100L) * 100;
        return (int) (century + year < earliest ? century + 100 : century);
    }

    @Deprecated
    public static long UTC(int year, int month, int date, int hrs, int min, int sec) {
        return LegacyCalendar.localMillis(year + 1900L, month, date, hrs, min, sec, 0);
    }

    /**
     * The local fields in the default zone: astronomical year, month, day of month, day of week
     * from Sunday, hours, minutes, seconds and milliseconds.
     */
    private long[] fields() {
        return fieldsAt(TimeZone.defaultRef().getOffset(time));
    }

    private long[] fieldsAt(int offset) {
        long epochDay = Math.floorDiv(time, LegacyCalendar.DAY);
        long ofDay = Math.floorMod(time, LegacyCalendar.DAY) + offset;
        epochDay += Math.floorDiv(ofDay, LegacyCalendar.DAY);
        ofDay = Math.floorMod(ofDay, LegacyCalendar.DAY);
        long[] date = LegacyCalendar.fields(epochDay);
        return new long[] {
            date[0], date[1], date[2], Math.floorMod(epochDay + 4, 7L),
            ofDay / 3_600_000, ofDay / 60_000 % 60, ofDay / 1000 % 60, ofDay % 1000,
        };
    }

    /** Sets the time from local fields in the default zone, one of them replaced. */
    private void set(int field, long value) {
        long[] f = fields();
        f[field] = value;
        time = TimeZone.defaultRef().localToUtc(LegacyCalendar.localMillis(f[0], f[1], f[2], f[4], f[5], f[6], f[7]));
    }

    private static long eraYear(long year) {
        return year >= 1 ? year : 1 - year;
    }

    @Deprecated
    public int getYear() {
        return (int) (eraYear(fields()[0]) - 1900);
    }

    @Deprecated
    public void setYear(int year) {
        set(0, year + 1900L);
    }

    @Deprecated
    public int getMonth() {
        return (int) fields()[1];
    }

    @Deprecated
    public void setMonth(int month) {
        set(1, month);
    }

    @Deprecated
    public int getDate() {
        return (int) fields()[2];
    }

    @Deprecated
    public void setDate(int date) {
        set(2, date);
    }

    @Deprecated
    public int getDay() {
        return (int) fields()[3];
    }

    @Deprecated
    public int getHours() {
        return (int) fields()[4];
    }

    @Deprecated
    public void setHours(int hours) {
        set(4, hours);
    }

    @Deprecated
    public int getMinutes() {
        return (int) fields()[5];
    }

    @Deprecated
    public void setMinutes(int minutes) {
        set(5, minutes);
    }

    @Deprecated
    public int getSeconds() {
        return (int) fields()[6];
    }

    @Deprecated
    public void setSeconds(int seconds) {
        set(6, seconds);
    }

    public long getTime() {
        return time;
    }

    public void setTime(long time) {
        this.time = time;
    }

    public boolean before(Date when) {
        return getTime() < when.getTime();
    }

    public boolean after(Date when) {
        return getTime() > when.getTime();
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof Date date && getTime() == date.getTime();
    }

    @Override
    public int compareTo(Date anotherDate) {
        return Long.compare(getTime(), anotherDate.getTime());
    }

    @Override
    public int hashCode() {
        long t = getTime();
        return (int) t ^ (int) (t >>> 32);
    }

    /** {@code EEE MMM dd HH:mm:ss zzz yyyy}, the zone's short US English name and the era year. */
    @Override
    public String toString() {
        TimeZone zone = TimeZone.defaultRef();
        int offset = zone.getOffset(time);
        long[] f = fieldsAt(offset);
        StringBuilder s = new StringBuilder(28).append(DAYS[(int) f[3]]).append(' ').append(MONTHS[(int) f[1]]).append(' ');
        twoDigits(s, f[2]).append(' ');
        time(s, f).append(' ');
        s.append(zone.__jrtShortName(this, offset));
        return s.append(' ').append(eraYear(f[0])).toString();
    }

    /** {@code d MMM yyyy HH:mm:ss 'GMT'} in UTC, with the era year. */
    @Deprecated
    public String toGMTString() {
        long[] f = fieldsAt(0);
        StringBuilder s = new StringBuilder(24).append(f[2]).append(' ').append(MONTHS[(int) f[1]]).append(' ');
        s.append(eraYear(f[0])).append(' ');
        return time(s, f).append(" GMT").toString();
    }

    private static StringBuilder time(StringBuilder s, long[] f) {
        twoDigits(s, f[4]).append(':');
        twoDigits(s, f[5]).append(':');
        return twoDigits(s, f[6]);
    }

    private static StringBuilder twoDigits(StringBuilder s, long value) {
        return s.append((char) ('0' + value / 10)).append((char) ('0' + value % 10));
    }

    /** Minutes to add to local time for UTC, truncated toward zero. */
    @Deprecated
    public int getTimezoneOffset() {
        return -(TimeZone.defaultRef().getOffset(time) / 60_000);
    }

    /** IllegalArgumentException wrapping the ArithmeticException when the milliseconds overflow. */
    public static Date from(Instant instant) {
        try {
            return new Date(instant.toEpochMilli());
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException(e);
        }
    }

    public Instant toInstant() {
        return Instant.ofEpochMilli(getTime());
    }

    /**
     * The format {@code MessageFormat} gives a date in an element that names none, as its API
     * docs say. MessageFormat calls it on the argument, so date formatting is linked only into a
     * program that makes a {@code Date}.
     */
    public Format __jrtMessageFormat(Locale locale) {
        return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale);
    }
}
