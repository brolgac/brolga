package java.util;

import java.time.Instant;
import java.time.ZonedDateTime;

/**
 * Calendar fields in {@link LegacyCalendar}'s arithmetic, the one Date's deprecated methods use.
 * The cutover is 1582-10-15 by default; {@code setGregorianChange} also takes
 * {@code new Date(Long.MIN_VALUE)}, a calendar that is always Gregorian, and
 * {@code new Date(Long.MAX_VALUE)}, one that is always Julian, and throws for any other date.
 * Weeks, days of the year and days of the week in the month count days, so a cutover's skipped days
 * take no room, as on the JDK by probe (tests/fixtures/UtilCalendars.java).
 */
public class GregorianCalendar extends Calendar {
    public static final int BC = 0;
    public static final int AD = 1;

    private static final long DAY = LegacyCalendar.DAY;

    /** The number of 1 January 1970 when 1 January of year 1 is day 1. */
    private static final long DAY_OF_1970 = 719_163;

    /** 1582-10-15T00:00Z. */
    private static final long DEFAULT_CHANGE = LegacyCalendar.CUTOVER * DAY;

    private static final int[] MINIMUM = {0, 1, 0, 1, 0, 1, 1, 1, 1, 0, 0, 0, 0, 0, 0, -46_800_000, 0};
    private static final int[] LEAST_MAXIMUM = {1, 292_269_054, 11, 50, 3, 28, 355, 7, 3, 1, 11, 23, 59, 59, 999, 50_400_000, 1_200_000};
    private static final int[] MAXIMUM = {1, 292_278_994, 11, 53, 6, 31, 366, 7, 6, 1, 11, 23, 59, 59, 999, 50_400_000, 7_200_000};

    /** The least maxima under a pure Gregorian or pure Julian calendar, which the JVM takes from its cutover year. */
    private static final int[] LEAST_MAXIMUM_GREGORIAN = {1, 292_269_054, 11, 52, 4, 28, 230, 7, 3, 1, 11, 23, 59, 59, 999, 50_400_000, 1_200_000};
    private static final int[] LEAST_MAXIMUM_JULIAN = {1, 292_269_054, 4, 1, 2, 28, 4, 7, 3, 1, 11, 23, 59, 59, 999, 50_400_000, 1_200_000};

    /**
     * The fields that rank the date combinations of the Javadoc's resolution table, in its order:
     * each one's own field, and the day of the week where it has one. The year and month do not
     * count, by probe. The own field must be set for the combination to be chosen, and the day of
     * the week too, unless no combination has all its fields set.
     */
    private static final int[][] DATE_COMBINATIONS = {
        {DAY_OF_MONTH},
        {WEEK_OF_MONTH, DAY_OF_WEEK},
        {DAY_OF_WEEK_IN_MONTH, DAY_OF_WEEK},
        {DAY_OF_YEAR},
        {WEEK_OF_YEAR, DAY_OF_WEEK},
    };
    private static final int BY_DAY_OF_MONTH = 0;
    private static final int BY_WEEK_OF_MONTH = 1;
    private static final int BY_DAY_OF_WEEK_IN_MONTH = 2;
    private static final int BY_DAY_OF_YEAR = 3;
    private static final int BY_WEEK_OF_YEAR = 4;

    private long gregorianChange = DEFAULT_CHANGE;

    /** The first Gregorian day, or Long.MIN_VALUE or Long.MAX_VALUE. */
    private long cutover = LegacyCalendar.CUTOVER;

    public GregorianCalendar() {
        this(TimeZone.getDefault(), Locale.getDefault(Locale.Category.FORMAT));
    }

    public GregorianCalendar(TimeZone zone) {
        this(zone, Locale.getDefault(Locale.Category.FORMAT));
    }

    public GregorianCalendar(Locale aLocale) {
        this(TimeZone.getDefault(), aLocale);
    }

    @SuppressWarnings("this-escape")
    public GregorianCalendar(TimeZone zone, Locale aLocale) {
        super(zone, aLocale);
        setTimeInMillis(System.currentTimeMillis());
    }

    public GregorianCalendar(int year, int month, int dayOfMonth) {
        this(year, month, dayOfMonth, 0, 0, 0);
    }

    public GregorianCalendar(int year, int month, int dayOfMonth, int hourOfDay, int minute) {
        this(year, month, dayOfMonth, hourOfDay, minute, 0);
    }

    /**
     * Sets the date, the hour of the day, the minute and the second, and marks AM_PM and the hour as
     * computed, as on the JDK by probe.
     */
    @SuppressWarnings("this-escape")
    public GregorianCalendar(int year, int month, int dayOfMonth, int hourOfDay, int minute, int second) {
        super(TimeZone.getDefault(), Locale.getDefault(Locale.Category.FORMAT));
        set(year, month, dayOfMonth);
        set(HOUR_OF_DAY, hourOfDay);
        setComputed(AM_PM, hourOfDay < 12 ? AM : PM);
        setComputed(HOUR, hourOfDay % 12);
        set(MINUTE, minute);
        set(SECOND, second);
    }

    /**
     * Takes the default cutover, Long.MIN_VALUE or Long.MAX_VALUE; any other date throws. Pending
     * fields are resolved under the old cutover, and the fields keep their values until the time
     * changes, as on the JDK by probe.
     */
    public void setGregorianChange(Date date) {
        long change = date.getTime();
        if (change != DEFAULT_CHANGE && change != Long.MIN_VALUE && change != Long.MAX_VALUE) {
            throw new UnsupportedOperationException("A Gregorian change other than 1582-10-15, Long.MIN_VALUE or "
                    + "Long.MAX_VALUE is not in this build");
        }
        complete();
        gregorianChange = change;
        cutover = change == DEFAULT_CHANGE ? LegacyCalendar.CUTOVER : change;
    }

    public final Date getGregorianChange() {
        return new Date(gregorianChange);
    }

    /**
     * A proleptic Gregorian calendar in the zone, with weeks that start on Monday and need four
     * days in the first, at the instant to the millisecond.
     */
    public static GregorianCalendar from(ZonedDateTime zdt) {
        long millis;
        try {
            Instant instant = zdt.toInstant();
            if (instant.getEpochSecond() < Long.MIN_VALUE / 1000L) {
                throw new ArithmeticException("long overflow");
            }
            millis = instant.toEpochMilli();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException(e);
        }
        return (GregorianCalendar) new Calendar.Builder()
                .setCalendarType("iso8601")
                .setTimeZone(TimeZone.getTimeZone(zdt.getZone()))
                .setInstant(millis)
                .build();
    }

    public ZonedDateTime toZonedDateTime() {
        return ZonedDateTime.ofInstant(Instant.ofEpochMilli(getTimeInMillis()), getTimeZone().toZoneId());
    }

    /** Gregorian after the cutover year and Julian up to it, with astronomical years. */
    public boolean isLeapYear(int year) {
        boolean gregorian = cutover == Long.MIN_VALUE || cutover != Long.MAX_VALUE && year > 1582;
        return gregorian ? LegacyCalendar.gregorianMonthLength(year, FEBRUARY) == 29 : Math.floorMod(year, 4) == 0;
    }

    @Override
    public String getCalendarType() {
        return "gregory";
    }

    @Override
    public boolean equals(Object obj) {
        return super.equals(obj) && gregorianChange == ((GregorianCalendar) obj).gregorianChange;
    }

    /**
     * The calendar's hash mixed with the cutover's day, counted with 1 January of year 1 as day 1
     * and a part day rounded away from zero, which gives the JDK's numbers by probe.
     */
    @Override
    public int hashCode() {
        long change = gregorianChange;
        long days = change < 0 ? Math.floorDiv(change, DAY) : -Math.floorDiv(-change, DAY);
        return super.hashCode() ^ (int) (days + DAY_OF_1970);
    }

    @Override
    public int getMinimum(int field) {
        return MINIMUM[field];
    }

    @Override
    public int getMaximum(int field) {
        return MAXIMUM[field];
    }

    @Override
    public int getGreatestMinimum(int field) {
        if (field == DAY_OF_MONTH && gregorianChange != DEFAULT_CHANGE) {
            return gregorianChange == Long.MIN_VALUE ? 16 : 18;
        }
        return MINIMUM[field];
    }

    @Override
    public int getLeastMaximum(int field) {
        int[] table = gregorianChange == DEFAULT_CHANGE ? LEAST_MAXIMUM
                : gregorianChange == Long.MIN_VALUE ? LEAST_MAXIMUM_GREGORIAN : LEAST_MAXIMUM_JULIAN;
        return table[field];
    }

    @Override
    public int getActualMinimum(int field) {
        return MINIMUM[field];
    }

    /**
     * In BC with a Julian calendar the week maxima read the era year as a Julian year AD, as on the
     * JDK by probe: the month's weeks are that year's, and the year's weeks start on its weekday but
     * run for the BC year's length. A pure Gregorian calendar uses the BC year's own weeks.
     *
     * <p>Pending fields are resolved in a copy, so they stay pending here, as on the JDK by probe.
     */
    @Override
    public int getActualMaximum(int field) {
        if (!isTimeSet || !areFieldsSet) {
            GregorianCalendar resolved = (GregorianCalendar) clone();
            resolved.setLenient(true);
            resolved.complete();
            return resolved.getActualMaximum(field);
        }
        long day = localDay();
        long year = astronomicalYear();
        boolean julianBc = julianBc();
        long weekYear = julianBc ? internalGet(YEAR) : year;
        long weekCutover = julianBc ? Long.MAX_VALUE : cutover;
        long weekYearStart = LegacyCalendar.day(weekYear, JANUARY, 1, weekCutover);
        long monthStart = LegacyCalendar.day(weekYear, internalGet(MONTH), 1, weekCutover);
        return switch (field) {
            case DAY_OF_MONTH -> (int) LegacyCalendar.fields(monthEnd(year, internalGet(MONTH)), cutover)[2];
            case DAY_OF_YEAR -> (int) (yearStart(year + 1) - yearStart(year));
            case WEEK_OF_YEAR -> weeksBetween(weekYearStart, weekYearStart + yearStart(year + 1) - yearStart(year));
            case WEEK_OF_MONTH -> LegacyCalendar.week(monthStart, LegacyCalendar.day(weekYear, internalGet(MONTH) + 1L, 1, weekCutover) - 1,
                    getFirstDayOfWeek(), getMinimalDaysInFirstWeek());
            case DAY_OF_WEEK_IN_MONTH -> {
                long start = monthStart(year, internalGet(MONTH));
                yield (int) ((monthEnd(year, internalGet(MONTH)) - start - Math.floorMod(day - start, 7L)) / 7) + 1;
            }
            case YEAR -> lastYear();
            default -> MAXIMUM[field];
        };
    }

    /**
     * The last era year of the current era: the year of the end of the long millisecond range at
     * the current offset, or the year before when the current day of the year and time of day fall
     * past that end, as on the JDK by probe. In BC the JDK applies the offset twice.
     */
    private int lastYear() {
        boolean ad = internalGet(ERA) == AD;
        long limit = ad ? Long.MAX_VALUE : Long.MIN_VALUE;
        long offset = (internalGet(ZONE_OFFSET) + internalGet(DST_OFFSET)) * (ad ? 1L : 2L);
        long limitTime = Math.floorMod(limit, DAY) + offset;
        long limitDay = Math.floorDiv(limit, DAY) + Math.floorDiv(limitTime, DAY);
        limitTime = Math.floorMod(limitTime, DAY);
        long year = LegacyCalendar.fields(limitDay, cutover)[0];
        long day = yearStart(year) + internalGet(DAY_OF_YEAR) - 1;
        int order = day != limitDay ? Long.compare(day, limitDay) : Long.compare(localTimeOfDay(), limitTime);
        int eraYear = (int) (ad ? year : 1 - year);
        return (ad ? order <= 0 : order >= 0) ? eraYear : eraYear - 1;
    }

    @Override
    public Object clone() {
        return super.clone();
    }

    @Override
    public TimeZone getTimeZone() {
        return super.getTimeZone();
    }

    @Override
    public void setTimeZone(TimeZone zone) {
        super.setTimeZone(zone);
    }

    @Override
    public final boolean isWeekDateSupported() {
        return true;
    }

    /**
     * The astronomical year of the week that holds the current day. In BC with a Julian calendar the next year's first week is placed
     * as if that year began on the weekday of the next era year's January 1 read as a year AD, as on
     * the JDK by probe.
     */
    @Override
    public int getWeekYear() {
        complete();
        long year = astronomicalYear();
        long day = localDay();
        if (!julianBc()) {
            return (int) weekYear(year, day, cutover);
        }
        long adNext = LegacyCalendar.day(internalGet(YEAR) - 1L, JANUARY, 1, cutover);
        long nextWeekOne = yearStart(year + 1) + LegacyCalendar.weekStart(adNext, 1, getFirstDayOfWeek(), getMinimalDaysInFirstWeek()) - adNext;
        if (day >= nextWeekOne) {
            return (int) year + 1;
        }
        return day < LegacyCalendar.weekStart(yearStart(year), 1, getFirstDayOfWeek(), getMinimalDaysInFirstWeek()) ? (int) year - 1 : (int) year;
    }

    private boolean julianBc() {
        return internalGet(ERA) == BC && cutover != Long.MIN_VALUE;
    }

    @Override
    public void setWeekDate(int weekYear, int weekOfYear, int dayOfWeek) {
        if (dayOfWeek < SUNDAY || dayOfWeek > SATURDAY) {
            throw new IllegalArgumentException("invalid dayOfWeek: " + dayOfWeek);
        }
        if (!isLenient() && (weekOfYear < 1 || weekOfYear > weeksInYear(weekYear))) {
            throw new IllegalArgumentException();
        }
        complete();
        long day = LegacyCalendar.weekStart(yearStart(weekYear), weekOfYear, getFirstDayOfWeek(), getMinimalDaysInFirstWeek())
                + Math.floorMod(dayOfWeek - getFirstDayOfWeek(), 7);
        setLocal(day, localTimeOfDay());
    }

    @Override
    public int getWeeksInWeekYear() {
        complete();
        return weeksInYear(weekYear(astronomicalYear(), localDay(), cutover));
    }

    @Override
    protected void computeFields() {
        TimeZone zone = getTimeZone();
        int standard = stamp(ZONE_OFFSET) > COMPUTED ? fields[ZONE_OFFSET] : zone.standardOffset(time);
        int saving = stamp(DST_OFFSET) > COMPUTED ? fields[DST_OFFSET] : zone.getOffset(time) - zone.standardOffset(time);
        int offset = standard + saving;
        long localPart = Math.floorMod(time, DAY) + offset;
        long day = Math.floorDiv(time, DAY) + Math.floorDiv(localPart, DAY);
        int timeOfDay = (int) Math.floorMod(localPart, DAY);
        long[] date = LegacyCalendar.fields(day, cutover);
        long year = date[0];
        int month = (int) date[1];
        long yearStart = yearStart(year);
        long monthStart = monthStart(year, month);
        int firstDay = getFirstDayOfWeek();
        int minimalDays = getMinimalDaysInFirstWeek();
        fields[ERA] = year >= 1 ? AD : BC;
        fields[YEAR] = (int) (year >= 1 ? year : 1 - year);
        fields[MONTH] = month;
        fields[DAY_OF_MONTH] = (int) date[2];
        fields[DAY_OF_WEEK] = LegacyCalendar.dayOfWeek(day);
        fields[DAY_OF_YEAR] = (int) (day - yearStart) + 1;
        fields[DAY_OF_WEEK_IN_MONTH] = (int) (day - monthStart) / 7 + 1;
        fields[WEEK_OF_MONTH] = LegacyCalendar.week(monthStart, day, firstDay, minimalDays);
        long weekYear = weekYear(year, day, cutover);
        fields[WEEK_OF_YEAR] = LegacyCalendar.week(yearStart(weekYear), day, firstDay, minimalDays);
        fields[AM_PM] = timeOfDay / 43_200_000;
        fields[HOUR] = timeOfDay / 3_600_000 % 12;
        fields[HOUR_OF_DAY] = timeOfDay / 3_600_000;
        fields[MINUTE] = timeOfDay / 60_000 % 60;
        fields[SECOND] = timeOfDay / 1000 % 60;
        fields[MILLISECOND] = timeOfDay % 1000;
        fields[ZONE_OFFSET] = standard;
        fields[DST_OFFSET] = saving;
    }

    /**
     * Resolves the fields as the Javadoc's table says: the date combination whose most recent field
     * was set last, ties going to the one whose own field was set later and then to the earlier row, and the hour of the day unless both AM_PM and the
     * hour are set and one of them later. Unset fields take the values of 1970-01-01T00:00 and the first day
     * of the week. Fields set outside the lenient ranges, or that the time does not reproduce, throw
     * when the calendar is not lenient. A ZONE_OFFSET or DST_OFFSET set since the last computation
     * replaces the zone's, for the time and for the fields computed from it.
     */
    @Override
    protected void computeTime() {
        if (!isLenient()) {
            for (int field = 0; field < FIELD_COUNT; field++) {
                if (stamp(field) > COMPUTED && (fields[field] < MINIMUM[field] || fields[field] > MAXIMUM[field])) {
                    throw new IllegalArgumentException(FIELD_NAMES[field]);
                }
            }
        }
        int combination = dateCombination();
        boolean byHourOfDay = stamp(AM_PM) == UNSET || stamp(HOUR) == UNSET
                ? stamp(HOUR_OF_DAY) != UNSET || stamp(AM_PM) == UNSET && stamp(HOUR) == UNSET
                : stamp(HOUR_OF_DAY) > Math.max(stamp(AM_PM), stamp(HOUR));
        long hour = byHourOfDay ? internalGet(HOUR_OF_DAY) : value(AM_PM, AM) * 12L + internalGet(HOUR);
        long timeOfDay = hour * 3_600_000L + internalGet(MINUTE) * 60_000L + internalGet(SECOND) * 1000L + internalGet(MILLISECOND);
        long year = value(ERA, AD) == BC ? 1L - value(YEAR, 1970) : value(YEAR, 1970);
        long local;
        if (combination == BY_DAY_OF_MONTH) {
            if (!isLenient()) {
                checkExists(year, internalGet(MONTH), value(DAY_OF_MONTH, 1));
            }
            local = LegacyCalendar.localMillis(year, internalGet(MONTH), value(DAY_OF_MONTH, 1), timeOfDay, cutover);
        } else {
            local = (resolveDay(combination, year) + Math.floorDiv(timeOfDay, DAY)) * DAY + Math.floorMod(timeOfDay, DAY);
        }
        long utc = toUtc(local);
        if (!isLenient()) {
            checkFields(utc);
        }
        time = utc;
    }

    private int dateCombination() {
        int best = bestCombination(true);
        if (best < 0) {
            best = bestCombination(false);
        }
        if (best >= 0) {
            return best;
        }
        return stamp(DAY_OF_WEEK) != UNSET ? BY_DAY_OF_WEEK_IN_MONTH : BY_DAY_OF_MONTH;
    }

    /** The combination with the latest set field among those whose fields are set, or -1. */
    private int bestCombination(boolean needDayOfWeek) {
        int best = -1;
        int bestLatest = UNSET;
        int bestOwn = UNSET;
        for (int i = 0; i < DATE_COMBINATIONS.length; i++) {
            int[] combination = DATE_COMBINATIONS[i];
            int own = stamp(combination[0]);
            boolean withDayOfWeek = combination.length > 1;
            if (own == UNSET || needDayOfWeek && withDayOfWeek && stamp(DAY_OF_WEEK) == UNSET) {
                continue;
            }
            int latest = withDayOfWeek ? Math.max(own, stamp(DAY_OF_WEEK)) : own;
            if (latest > bestLatest || latest == bestLatest && own > bestOwn) {
                best = i;
                bestLatest = latest;
                bestOwn = own;
            }
        }
        return best;
    }

    private long resolveDay(int combination, long year) {
        int firstDay = getFirstDayOfWeek();
        int minimalDays = getMinimalDaysInFirstWeek();
        int dayOfWeek = value(DAY_OF_WEEK, firstDay);
        int month = internalGet(MONTH);
        return switch (combination) {
            case BY_WEEK_OF_MONTH -> LegacyCalendar.weekStart(monthStart(year, month), value(WEEK_OF_MONTH, 1), firstDay, minimalDays)
                    + Math.floorMod(dayOfWeek - firstDay, 7);
            case BY_DAY_OF_WEEK_IN_MONTH -> {
                int n = value(DAY_OF_WEEK_IN_MONTH, 1);
                if (n > 0) {
                    long start = monthStart(year, month);
                    yield start + Math.floorMod(dayOfWeek - LegacyCalendar.dayOfWeek(start), 7) + (n - 1) * 7L;
                }
                long end = monthEnd(year, month);
                yield end - Math.floorMod(LegacyCalendar.dayOfWeek(end) - dayOfWeek, 7) + (n + 1) * 7L;
            }
            case BY_DAY_OF_YEAR -> yearStart(year) + value(DAY_OF_YEAR, 1) - 1;
            case BY_WEEK_OF_YEAR -> LegacyCalendar.weekStart(yearStart(year), value(WEEK_OF_YEAR, 1), firstDay, minimalDays)
                    + Math.floorMod(dayOfWeek - firstDay, 7);
            default -> throw new IllegalStateException();
        };
    }

    /** IllegalArgumentException for a day of the month that a cutover skips. */
    private void checkExists(long year, int month, int dayOfMonth) {
        long gregorian = LegacyCalendar.gregorianDay(year, month + 1) + dayOfMonth - 1;
        long julian = LegacyCalendar.julianDay(year, month + 1) + dayOfMonth - 1;
        if (gregorian < cutover && julian >= cutover) {
            throw new IllegalArgumentException("the specified date doesn't exist");
        }
    }

    /** IllegalArgumentException naming the first set field that the time does not reproduce. */
    private void checkFields(long utc) {
        int[] given = fields.clone();
        long saved = time;
        time = utc;
        computeFields();
        time = saved;
        int[] computed = fields;
        fields = given;
        for (int field = 0; field < FIELD_COUNT; field++) {
            if (stamp(field) > COMPUTED && given[field] != computed[field]) {
                throw new IllegalArgumentException(FIELD_NAMES[field] + ": " + given[field] + " -> " + computed[field]);
            }
        }
    }

    /**
     * The instant of a local time: through the zone, unless ZONE_OFFSET or DST_OFFSET was set, in
     * which case the set ones replace the zone's.
     */
    private long toUtc(long local) {
        TimeZone zone = getTimeZone();
        boolean zoneSet = stamp(ZONE_OFFSET) > COMPUTED;
        boolean dstSet = stamp(DST_OFFSET) > COMPUTED;
        long utc = zone.localToUtc(local);
        if (!zoneSet && !dstSet) {
            return utc;
        }
        int standard = zone.standardOffset(utc);
        int zoneOffset = zoneSet ? fields[ZONE_OFFSET] : standard;
        int dstOffset = dstSet ? fields[DST_OFFSET] : zone.getOffset(utc) - standard;
        return local - zoneOffset - dstOffset;
    }

    /**
     * A field's value, or a default when unset. The month and the time fields but AM_PM need no
     * default: they are read as stored, zero after clear() and computed after getTimeInMillis(), as on the JDK by
     * probe.
     */
    private int value(int field, int otherwise) {
        return stamp(field) != UNSET ? fields[field] : otherwise;
    }

    /** The astronomical year of the computed fields. */
    private long astronomicalYear() {
        return internalGet(ERA) == AD ? internalGet(YEAR) : 1L - internalGet(YEAR);
    }

    /** The offset the computed fields show: the zone's, or one set through the offset fields. */
    private int fieldOffset() {
        return internalGet(ZONE_OFFSET) + internalGet(DST_OFFSET);
    }

    /** The local day the computed fields show. */
    private long localDay() {
        long localPart = Math.floorMod(time, DAY) + fieldOffset();
        return Math.floorDiv(time, DAY) + Math.floorDiv(localPart, DAY);
    }

    private long localTimeOfDay() {
        return Math.floorMod(Math.floorMod(time, DAY) + fieldOffset(), DAY);
    }

    /** Moves to a local day and time of day, keeping the zone's rules for the local time. */
    private void setLocal(long day, long timeOfDay) {
        setTimeInMillis(getTimeZone().localToUtc(day * DAY + timeOfDay));
    }

    /**
     * Sets a local time reached by rolling the hour. A time in a gap moves the way the roll went:
     * forward past the gap, or back before it with the offset after the gap, as on the JDK by probe.
     */
    private void setLocalHour(long local, boolean back) {
        TimeZone zone = getTimeZone();
        long utc = zone.localToUtc(local);
        setTimeInMillis(back ? local - zone.getOffset(utc) : utc);
    }

    private long yearStart(long year) {
        return LegacyCalendar.day(year, JANUARY, 1, cutover);
    }

    private long monthStart(long year, int month) {
        return LegacyCalendar.day(year, month, 1, cutover);
    }

    private long monthEnd(long year, int month) {
        return LegacyCalendar.day(year, month + 1L, 1, cutover) - 1;
    }

    /** The year whose weeks hold a day of {@code year}: the next one in week 1 of the next year. */
    private long weekYear(long year, long day, long cutover) {
        int firstDay = getFirstDayOfWeek();
        int minimalDays = getMinimalDaysInFirstWeek();
        if (day >= LegacyCalendar.weekStart(LegacyCalendar.day(year + 1, JANUARY, 1, cutover), 1, firstDay, minimalDays)) {
            return year + 1;
        }
        if (day < LegacyCalendar.weekStart(LegacyCalendar.day(year, JANUARY, 1, cutover), 1, firstDay, minimalDays)) {
            return year - 1;
        }
        return year;
    }

    private int weeksInYear(long year) {
        return weeksBetween(yearStart(year), yearStart(year + 1));
    }

    /** The weeks from the first week of a year starting on one day to that of the next year starting on another. */
    private int weeksBetween(long start, long nextStart) {
        int firstDay = getFirstDayOfWeek();
        int minimalDays = getMinimalDaysInFirstWeek();
        long first = LegacyCalendar.weekStart(start, 1, firstDay, minimalDays);
        return (int) ((LegacyCalendar.weekStart(nextStart, 1, firstDay, minimalDays) - first) / 7);
    }

    /**
     * Adds by the Javadoc's add rules: the field changes by the amount and larger fields carry.
     * Years and months keep the day of the month where the new month has it, and the last day
     * otherwise; days, weeks and half days move the instant and then correct for a change of offset;
     * hours and smaller move the instant. The era changes with the other fields kept, overflowing a
     * day the other era lacks.
     */
    @Override
    public void add(int field, int amount) {
        if (field < 0 || field >= ZONE_OFFSET) {
            throw new IllegalArgumentException();
        }
        if (amount == 0) {
            return;
        }
        complete();
        long day = localDay();
        long timeOfDay = localTimeOfDay();
        switch (field) {
            case ERA -> setEraYear(Math.max(BC, Math.min(AD, internalGet(ERA) + amount)), internalGet(YEAR), timeOfDay);
            case YEAR -> setYearMonth(internalGet(ERA), internalGet(YEAR) + (long) (internalGet(ERA) == AD ? amount : -amount),
                    internalGet(MONTH), timeOfDay);
            case MONTH -> setYearMonth(internalGet(ERA), internalGet(YEAR), internalGet(MONTH) + (long) amount, timeOfDay);
            case WEEK_OF_YEAR, WEEK_OF_MONTH, DAY_OF_WEEK_IN_MONTH -> moveKeepingOffset(7L * amount * DAY);
            case DAY_OF_MONTH, DAY_OF_YEAR, DAY_OF_WEEK -> moveKeepingOffset(amount * DAY);
            case AM_PM -> moveKeepingOffset(43_200_000L * amount);
            case HOUR, HOUR_OF_DAY -> setTimeInMillis(time + 3_600_000L * amount);
            case MINUTE -> setTimeInMillis(time + 60_000L * amount);
            case SECOND -> setTimeInMillis(time + 1000L * amount);
            default -> setTimeInMillis(time + amount);
        }
    }

    /** Moves the instant, then by the difference between the offsets before and after, as on the JDK by probe. */
    private void moveKeepingOffset(long delta) {
        long moved = time + delta;
        setTimeInMillis(moved + fieldOffset() - getTimeZone().getOffset(moved));
    }

    /** Moves to an era and era year with the month and day kept; a day the year lacks overflows. */
    private void setEraYear(int era, long eraYear, long timeOfDay) {
        long year = era == AD ? eraYear : 1L - eraYear;
        setLocal(LegacyCalendar.day(year, internalGet(MONTH), internalGet(DAY_OF_MONTH), cutover), timeOfDay);
    }

    /**
     * Moves to an era year and a month, which may overflow, keeping the day of the month if it
     * exists and taking the month's last day otherwise. In 1582 the day is kept and may overflow, as
     * on the JDK by probe.
     */
    private void setYearMonth(int era, long eraYear, long month, long timeOfDay) {
        long year = (era == AD ? eraYear : 1 - eraYear) + Math.floorDiv(month, 12L);
        int m = (int) Math.floorMod(month, 12L);
        int dayOfMonth = internalGet(DAY_OF_MONTH);
        if (cutover != LegacyCalendar.CUTOVER || year != 1582) {
            dayOfMonth = (int) Math.min(dayOfMonth, LegacyCalendar.fields(monthEnd(year, m), cutover)[2]);
        }
        setLocal(LegacyCalendar.day(year, m, dayOfMonth, cutover), timeOfDay);
    }

    @Override
    public void roll(int field, boolean up) {
        roll(field, up ? 1 : -1);
    }

    /** Changes one field within its range for the larger fields, which stay as they are. */
    @Override
    public void roll(int field, int amount) {
        if (field < 0 || field >= ZONE_OFFSET) {
            throw new IllegalArgumentException();
        }
        if (amount == 0) {
            return;
        }
        complete();
        long day = localDay();
        long timeOfDay = localTimeOfDay();
        long year = astronomicalYear();
        int month = internalGet(MONTH);
        switch (field) {
            case ERA -> setEraYear(Math.floorMod(internalGet(ERA) + amount, 2), internalGet(YEAR), timeOfDay);
            case YEAR -> setEraYear(internalGet(ERA), Math.floorMod(internalGet(YEAR) - 1L + amount, getActualMaximum(YEAR)) + 1,
                    timeOfDay);
            case MONTH -> setYearMonth(internalGet(ERA), internalGet(YEAR), Math.floorMod(month + amount, 12), timeOfDay);
            case DAY_OF_MONTH -> setLocal(rollWithin(day, monthStart(year, month), monthEnd(year, month) + 1, amount), timeOfDay);
            case DAY_OF_YEAR -> setLocal(rollWithin(day, yearStart(year), yearStart(year + 1), amount), timeOfDay);
            case DAY_OF_WEEK -> {
                int rel = Math.floorMod(internalGet(DAY_OF_WEEK) - getFirstDayOfWeek(), 7);
                setLocal(day - rel + Math.floorMod(rel + amount, 7), timeOfDay);
            }
            case WEEK_OF_MONTH -> {
                long rolled = rollWeek(day, internalGet(WEEK_OF_MONTH), 1, getActualMaximum(WEEK_OF_MONTH), amount);
                setLocal(Math.max(monthStart(year, month), Math.min(monthEnd(year, month), rolled)), timeOfDay);
            }
            case WEEK_OF_YEAR -> setLocal(rollWeekOfYear(day, year, amount), timeOfDay);
            case DAY_OF_WEEK_IN_MONTH -> {
                long start = monthStart(year, month);
                long first = start + Math.floorMod(day - start, 7L);
                long count = (monthEnd(year, month) - first) / 7 + 1;
                setLocal(first + Math.floorMod((day - first) / 7 + amount, count) * 7, timeOfDay);
            }
            case AM_PM -> setLocal(day, Math.floorMod(timeOfDay + 43_200_000L * amount, DAY));
            case HOUR -> setLocalHour(day * DAY + timeOfDay - internalGet(HOUR) * 3_600_000L
                    + Math.floorMod(internalGet(HOUR) + amount, 12) * 3_600_000L, amount < 0);
            case HOUR_OF_DAY -> setLocalHour(day * DAY + timeOfDay - internalGet(HOUR_OF_DAY) * 3_600_000L
                    + Math.floorMod(internalGet(HOUR_OF_DAY) + amount, 24) * 3_600_000L, amount < 0);
            case MINUTE -> setLocal(day, timeOfDay - internalGet(MINUTE) * 60_000L + Math.floorMod(internalGet(MINUTE) + amount, 60) * 60_000L);
            case SECOND -> setLocal(day, timeOfDay - internalGet(SECOND) * 1000L + Math.floorMod(internalGet(SECOND) + amount, 60) * 1000L);
            default -> setLocal(day, timeOfDay - internalGet(MILLISECOND) + Math.floorMod(internalGet(MILLISECOND) + amount, 1000));
        }
    }

    /** A day moved by an amount, wrapping within the days from start up to end, exclusive. */
    private static long rollWithin(long day, long start, long end, int amount) {
        return start + Math.floorMod(day - start + amount, end - start);
    }

    /**
     * A day moved by whole weeks through the year's week rows in which its weekday falls inside the
     * year and inside the year's own weeks, as on the JDK by probe. A day outside those rows, in a
     * week of the year before or after, starts from the nearest row; there the JDK differs.
     */
    private long rollWeekOfYear(long day, long year, int amount) {
        int firstDay = getFirstDayOfWeek();
        int minimalDays = getMinimalDaysInFirstWeek();
        long start = yearStart(year);
        long nextStart = yearStart(year + 1);
        long end = Math.min(nextStart, LegacyCalendar.weekStart(nextStart, 1, firstDay, minimalDays));
        long weekOne = LegacyCalendar.weekStart(start, 1, firstDay, minimalDays);
        long base = weekOne + Math.floorMod(day - weekOne, 7);
        long first = Math.max(0, -Math.floorDiv(base - start, 7));
        long last = Math.floorDiv(end - 1 - base, 7);
        long row = Math.max(first, Math.min(last, Math.floorDiv(day - base, 7)));
        return base + 7 * (first + Math.floorMod(row - first + amount, last - first + 1));
    }

    /** A day moved by whole weeks, its week wrapping within the weeks from first to last. */
    private static long rollWeek(long day, int week, int first, int last, int amount) {
        int target = first + Math.floorMod(week - first + amount, last - first + 1);
        return day + 7L * (target - week);
    }
}
