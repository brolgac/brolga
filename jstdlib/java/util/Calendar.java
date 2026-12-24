package java.util;

import java.io.Serializable;
import java.time.Instant;
import brolga.internal.LocaleSupport;
import brolga.internal.WeekRules;

/**
 * Calendar fields over a millisecond instant, in a time zone. Each field remembers whether it is
 * unset, computed from the time, or set, and in which order fields were set, because the Javadoc
 * resolves conflicting fields by the most recently set one. The time is recomputed from the fields
 * on the next read after a set, and every field is then recomputed from the time. The behaviour
 * comes from the Javadoc and from probes of the JDK (tests/fixtures/UtilCalendars.java).
 *
 * <p>{@code getInstance} gives a {@link GregorianCalendar}, and throws for the two locales the JDK
 * gives a non-Gregorian calendar. The {@link Builder} does the same for the types {@code buddhist}
 * and {@code japanese}, and ignores the {@code tz} extension of a locale, which {@code Locale} does
 * not keep. Display names are English only.
 */
public abstract class Calendar implements Serializable, Cloneable, Comparable<Calendar> {
    public static final int ERA = 0;
    public static final int YEAR = 1;
    public static final int MONTH = 2;
    public static final int WEEK_OF_YEAR = 3;
    public static final int WEEK_OF_MONTH = 4;
    public static final int DATE = 5;
    public static final int DAY_OF_MONTH = 5;
    public static final int DAY_OF_YEAR = 6;
    public static final int DAY_OF_WEEK = 7;
    public static final int DAY_OF_WEEK_IN_MONTH = 8;
    public static final int AM_PM = 9;
    public static final int HOUR = 10;
    public static final int HOUR_OF_DAY = 11;
    public static final int MINUTE = 12;
    public static final int SECOND = 13;
    public static final int MILLISECOND = 14;
    public static final int ZONE_OFFSET = 15;
    public static final int DST_OFFSET = 16;
    public static final int FIELD_COUNT = 17;
    public static final int SUNDAY = 1;
    public static final int MONDAY = 2;
    public static final int TUESDAY = 3;
    public static final int WEDNESDAY = 4;
    public static final int THURSDAY = 5;
    public static final int FRIDAY = 6;
    public static final int SATURDAY = 7;
    public static final int JANUARY = 0;
    public static final int FEBRUARY = 1;
    public static final int MARCH = 2;
    public static final int APRIL = 3;
    public static final int MAY = 4;
    public static final int JUNE = 5;
    public static final int JULY = 6;
    public static final int AUGUST = 7;
    public static final int SEPTEMBER = 8;
    public static final int OCTOBER = 9;
    public static final int NOVEMBER = 10;
    public static final int DECEMBER = 11;
    public static final int UNDECIMBER = 12;
    public static final int AM = 0;
    public static final int PM = 1;
    public static final int ALL_STYLES = 0;
    public static final int SHORT = 1;
    public static final int LONG = 2;
    public static final int NARROW_FORMAT = 4;
    public static final int NARROW_STANDALONE = 32772;
    public static final int SHORT_FORMAT = 1;
    public static final int LONG_FORMAT = 2;
    public static final int SHORT_STANDALONE = 32769;
    public static final int LONG_STANDALONE = 32770;

    static final String[] FIELD_NAMES = {
        "ERA", "YEAR", "MONTH", "WEEK_OF_YEAR", "WEEK_OF_MONTH", "DAY_OF_MONTH", "DAY_OF_YEAR", "DAY_OF_WEEK",
        "DAY_OF_WEEK_IN_MONTH", "AM_PM", "HOUR", "HOUR_OF_DAY", "MINUTE", "SECOND", "MILLISECOND", "ZONE_OFFSET",
        "DST_OFFSET",
    };

    /** A field's state when it holds no value. */
    static final int UNSET = 0;

    /** A field's state when its value was computed from the time; set fields count up from here. */
    static final int COMPUTED = 1;

    protected int[] fields = new int[FIELD_COUNT];
    protected boolean[] isSet = new boolean[FIELD_COUNT];
    protected long time;
    protected boolean isTimeSet;
    protected boolean areFieldsSet;

    /** Per field: UNSET, COMPUTED, or a number above COMPUTED that grows with each set. */
    private int[] stamp = new int[FIELD_COUNT];
    private int nextStamp = COMPUTED + 1;
    private boolean lenient = true;
    private TimeZone zone;

    /** Whether the fields still show the zone from before the last setTimeZone. */
    private boolean zoneChanged;
    private int firstDayOfWeek;
    private int minimalDaysInFirstWeek;

    protected Calendar() {
        this(TimeZone.getDefault(), Locale.getDefault(Locale.Category.FORMAT));
    }

    protected Calendar(TimeZone zone, Locale aLocale) {
        LocaleSupport.requireNoUnicodeKey(aLocale, "rg", "calendar week rules");
        LocaleSupport.requireNoUnicodeKey(aLocale, "fw", "calendar week rules");
        this.zone = zone;
        firstDayOfWeek = WeekRules.firstDayOfWeek(aLocale.getCountry());
        minimalDaysInFirstWeek = WeekRules.minimalDays(aLocale.getCountry());
    }

    public static Calendar getInstance() {
        Locale locale = Locale.getDefault(Locale.Category.FORMAT);
        LocaleSupport.requireNoUnicodeKey(locale, "tz", "calendar time zone");
        return getInstance(TimeZone.getDefault(), locale);
    }

    public static Calendar getInstance(TimeZone zone) {
        return getInstance(zone, Locale.getDefault(Locale.Category.FORMAT));
    }

    public static Calendar getInstance(Locale aLocale) {
        LocaleSupport.requireNoUnicodeKey(aLocale, "tz", "calendar time zone");
        return getInstance(TimeZone.getDefault(), aLocale);
    }

    /**
     * A GregorianCalendar at the current time. The JDK gives a Buddhist calendar for Thai in
     * Thailand and a Japanese imperial one for {@code ja_JP_JP}; those throw.
     */
    public static Calendar getInstance(TimeZone zone, Locale aLocale) {
        LocaleSupport.requireNoUnicodeKey(aLocale, "rg", "calendar week rules");
        LocaleSupport.requireNoUnicodeKey(aLocale, "fw", "calendar week rules");
        LocaleSupport.requireNoUnicodeKey(aLocale, "ca", "calendar selection");
        String language = aLocale.getLanguage();
        String country = aLocale.getCountry();
        if (language.equals("th") && country.equals("TH")
                || language.equals("ja") && country.equals("JP") && aLocale.getVariant().equals("JP")) {
            throw LocaleSupport.missing("The calendar of locale " + aLocale
                    + " is not Gregorian and is not in this build", aLocale);
        }
        return new GregorianCalendar(zone, aLocale);
    }

    /** The types the JDK lists. Building a calendar of {@code buddhist} or {@code japanese} throws. */
    private static final Set<String> AVAILABLE_TYPES = Set.of("gregory", "buddhist", "japanese");

    public static Set<String> getAvailableCalendarTypes() {
        return AVAILABLE_TYPES;
    }

    public static synchronized Locale[] getAvailableLocales() {
        return Locale.getAvailableLocales();
    }

    protected abstract void computeTime();

    protected abstract void computeFields();

    public final Date getTime() {
        return new Date(getTimeInMillis());
    }

    public final void setTime(Date date) {
        setTimeInMillis(date.getTime());
    }

    /**
     * Computes the time from pending fields. The field values are recomputed too, but which fields
     * count as set stays as it was, as on the JDK by probe.
     */
    public long getTimeInMillis() {
        if (!isTimeSet) {
            computeTime();
            isTimeSet = true;
            computeFields();
        }
        return time;
    }

    /**
     * Setting the time it already has leaves the fields as they are. Any other time drops an offset
     * set through ZONE_OFFSET or DST_OFFSET, so the fields show the zone's. Both as on the JDK by probe.
     */
    public void setTimeInMillis(long millis) {
        if (isTimeSet && areFieldsSet && time == millis) {
            return;
        }
        time = millis;
        isTimeSet = true;
        stamp[ZONE_OFFSET] = COMPUTED;
        stamp[DST_OFFSET] = COMPUTED;
        recomputeFields();
    }

    public int get(int field) {
        complete();
        return internalGet(field);
    }

    protected final int internalGet(int field) {
        return fields[field];
    }

    /**
     * Recomputes every field first when only the time is current, as after getTimeInMillis. After
     * setTimeZone the other fields keep the values of the zone before, as on the JDK by probe.
     */
    public void set(int field, int value) {
        if (isTimeSet && !areFieldsSet && !zoneChanged) {
            recomputeFields();
        }
        zoneChanged = false;
        fields[field] = value;
        stamp[field] = nextStamp++;
        isSet[field] = true;
        isTimeSet = false;
        areFieldsSet = false;
    }

    public final void set(int year, int month, int date) {
        set(YEAR, year);
        set(MONTH, month);
        set(DATE, date);
    }

    public final void set(int year, int month, int date, int hourOfDay, int minute) {
        set(year, month, date);
        set(HOUR_OF_DAY, hourOfDay);
        set(MINUTE, minute);
    }

    public final void set(int year, int month, int date, int hourOfDay, int minute, int second) {
        set(year, month, date, hourOfDay, minute);
        set(SECOND, second);
    }

    public final void clear() {
        for (int field = 0; field < FIELD_COUNT; field++) {
            clear(field);
        }
    }

    /** The other fields keep their values, computed or set; the time is worked out again. */
    public final void clear(int field) {
        fields[field] = 0;
        stamp[field] = UNSET;
        isSet[field] = false;
        isTimeSet = false;
        areFieldsSet = false;
        zoneChanged = false;
    }

    public final boolean isSet(int field) {
        return stamp[field] != UNSET;
    }

    /** Sets a field as computed, so it neither wins resolution by order nor is checked when strict. */
    final void setComputed(int field, int value) {
        fields[field] = value;
        stamp[field] = COMPUTED;
        isSet[field] = true;
    }

    /** A field's state: UNSET, COMPUTED, or larger for a field set later. */
    final int stamp(int field) {
        return stamp[field];
    }

    protected void complete() {
        getTimeInMillis();
        if (!areFieldsSet) {
            if (zoneChanged) {
                // The time is known, so the new zone decides the offsets that were set before it.
                stamp[ZONE_OFFSET] = COMPUTED;
                stamp[DST_OFFSET] = COMPUTED;
            }
            recomputeFields();
        }
    }

    final void recomputeFields() {
        computeFields();
        for (int field = 0; field < FIELD_COUNT; field++) {
            stamp[field] = COMPUTED;
            isSet[field] = true;
        }
        areFieldsSet = true;
        zoneChanged = false;
    }

    public String getDisplayName(int field, int style, Locale locale) {
        checkNameArguments(field, style, locale);
        int base = style & ~CalendarNames.STANDALONE;
        if (base == ALL_STYLES) {
            throw new IllegalArgumentException();
        }
        String[] names = CalendarNames.names(field, base, base != style);
        if (names == null) {
            return null;
        }
        int value = get(field);
        CalendarNames.requireData(locale, field, style, value);
        return field == DAY_OF_WEEK ? names[value - 1] : names[value];
    }

    public Map<String, Integer> getDisplayNames(int field, int style, Locale locale) {
        checkNameArguments(field, style, locale);
        CalendarNames.requireData(locale, field, style);
        complete();
        return CalendarNames.map(field, style & ~CalendarNames.STANDALONE,
                (style & CalendarNames.STANDALONE) != 0, locale);
    }

    private static void checkNameArguments(int field, int style, Locale locale) {
        int base = style & ~CalendarNames.STANDALONE;
        if (field < 0 || field >= FIELD_COUNT || base != ALL_STYLES && base != SHORT && base != LONG
                && base != NARROW_FORMAT) {
            throw new IllegalArgumentException();
        }
        Objects.requireNonNull(locale);
        CalendarNames.checkLocale(locale, field, style);
    }

    public String getCalendarType() {
        return getClass().getName();
    }

    /** The time. While it is not known, a lenient copy works it out, so that comparing changes no field and never throws. */
    private long currentTime() {
        if (isTimeSet) {
            return getTimeInMillis();
        }
        Calendar copy = (Calendar) clone();
        copy.setLenient(true);
        return copy.getTimeInMillis();
    }

    /** Equal when of one class, at one time, with equal leniency, week rules and zone. */
    @Override
    public boolean equals(Object obj) {
        return obj instanceof Calendar that && getClass() == that.getClass() && currentTime() == that.currentTime()
                && lenient == that.lenient && firstDayOfWeek == that.firstDayOfWeek
                && minimalDaysInFirstWeek == that.minimalDaysInFirstWeek && zone.equals(that.zone);
    }

    /**
     * The settings packed into one word, mixed with the time's hash. A program can print the
     * number, so it is the JDK's, by probe.
     */
    @Override
    public int hashCode() {
        int settings = (lenient ? 1 : 0) | firstDayOfWeek << 1 | minimalDaysInFirstWeek << 4 | zone.hashCode() << 7;
        // By probe, a time that is known is read from the field, past any override of getTimeInMillis.
        return settings ^ Long.hashCode(isTimeSet ? time : currentTime());
    }

    public boolean before(Object when) {
        return when instanceof Calendar calendar && compareTo(calendar) < 0;
    }

    public boolean after(Object when) {
        return when instanceof Calendar calendar && compareTo(calendar) > 0;
    }

    @Override
    public int compareTo(Calendar anotherCalendar) {
        return Long.compare(currentTime(), anotherCalendar.currentTime());
    }

    public abstract void add(int field, int amount);

    public abstract void roll(int field, boolean up);

    public void roll(int field, int amount) {
        for (; amount > 0; amount--) {
            roll(field, true);
        }
        for (; amount < 0; amount++) {
            roll(field, false);
        }
    }

    /** The fields change to the new zone when one is next read. */
    public void setTimeZone(TimeZone value) {
        zone = value;
        if (isTimeSet) {
            areFieldsSet = false;
            zoneChanged = true;
        }
    }

    public TimeZone getTimeZone() {
        return zone;
    }

    public void setLenient(boolean lenient) {
        this.lenient = lenient;
    }

    public boolean isLenient() {
        return lenient;
    }

    public void setFirstDayOfWeek(int value) {
        firstDayOfWeek = value;
        if (isTimeSet) {
            recomputeFields();
        }
    }

    public int getFirstDayOfWeek() {
        return firstDayOfWeek;
    }

    public void setMinimalDaysInFirstWeek(int value) {
        minimalDaysInFirstWeek = value;
        if (isTimeSet) {
            recomputeFields();
        }
    }

    public int getMinimalDaysInFirstWeek() {
        return minimalDaysInFirstWeek;
    }

    public boolean isWeekDateSupported() {
        return false;
    }

    public int getWeekYear() {
        throw new UnsupportedOperationException();
    }

    public void setWeekDate(int weekYear, int weekOfYear, int dayOfWeek) {
        throw new UnsupportedOperationException();
    }

    public int getWeeksInWeekYear() {
        throw new UnsupportedOperationException();
    }

    public abstract int getMinimum(int field);

    public abstract int getMaximum(int field);

    public abstract int getGreatestMinimum(int field);

    public abstract int getLeastMaximum(int field);

    /** The smallest value the field takes at the current time, by trying each candidate. */
    public int getActualMinimum(int field) {
        int value = getMinimum(field);
        while (value < getGreatestMinimum(field) && !accepts(field, value)) {
            value++;
        }
        return value;
    }

    /** The largest value the field takes at the current time, by trying each candidate. */
    public int getActualMaximum(int field) {
        int value = getMaximum(field);
        while (value > getLeastMaximum(field) && !accepts(field, value)) {
            value--;
        }
        return value;
    }

    private boolean accepts(int field, int value) {
        Calendar work = (Calendar) clone();
        work.setLenient(false);
        work.set(field, value);
        try {
            work.complete();
            return work.get(field) == value;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    @Override
    public Object clone() {
        try {
            Calendar copy = (Calendar) super.clone();
            copy.fields = fields.clone();
            copy.isSet = isSet.clone();
            copy.stamp = stamp.clone();
            copy.zone = (TimeZone) zone.clone();
            return copy;
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }

    /** The class, the time or {@code ?}, the settings and each field or {@code ?}. */
    @Override
    public String toString() {
        StringBuilder s = new StringBuilder(getClass().getName()).append("[time=");
        s.append(isTimeSet ? String.valueOf(time) : "?").append(",lenient=").append(lenient);
        s.append(",zone=").append(zone.getID()).append(",firstDayOfWeek=").append(firstDayOfWeek);
        s.append(",minimalDaysInFirstWeek=").append(minimalDaysInFirstWeek);
        for (int field = 0; field < FIELD_COUNT; field++) {
            s.append(',').append(FIELD_NAMES[field]).append('=').append(isSet(field) ? String.valueOf(fields[field]) : "?");
        }
        return s.append(']').toString();
    }

    public final Instant toInstant() {
        return Instant.ofEpochMilli(getTimeInMillis());
    }

    /**
     * Collects a time zone, a locale, week rules, leniency, a calendar type, and either an instant
     * or field values, then builds a calendar of them. {@code Calendar.set} resolves conflicting
     * fields by which was set last, so the builder keeps each field's last value and the order of
     * those last sets.
     */
    public static class Builder {
        private static final String GREGORY = "gregory";
        private static final String ISO8601 = "iso8601";

        private long instant;
        private boolean instantSet;

        /** Whether a call for fields got past its refusals, even one that then set none. */
        private boolean fieldsGiven;
        private final int[] values = new int[FIELD_COUNT];

        /** The first {@code count} entries are the fields that were set, the latest set last. */
        private final int[] order = new int[FIELD_COUNT];
        private int count;

        /** Whether a week date is in force, in {@code weekYear} and the week and weekday fields. */
        private boolean weekDate;
        private int weekYear;
        private TimeZone zone;
        private Locale locale;
        private boolean lenient = true;
        private String type;
        private int firstDayOfWeek;
        private int minimalDaysInFirstWeek;

        public Builder() {
        }

        public Builder setInstant(long instant) {
            // With no message, and after a setFields() that set nothing too, by probe
            // (tests/fixtures/CalendarBuilders.java).
            if (fieldsGiven) {
                throw new IllegalStateException();
            }
            this.instant = instant;
            instantSet = true;
            return this;
        }

        public Builder setInstant(Date instant) {
            return setInstant(instant.getTime());
        }

        public Builder set(int field, int value) {
            // A wrong field is reported even after an instant (tests/fixtures/CalendarBuilders.java).
            checkField(field);
            refuseAfterInstant();
            record(field, value);
            return this;
        }

        /** Does not call {@link #set}, so a subclass that overrides that is not asked, as on the JDK by probe. */
        public Builder setFields(int... fieldValuePairs) {
            // By probe (tests/fixtures/CalendarBuilders.java): an odd length is reported even after
            // an instant, which in turn is reported even for no pairs; the pairs before a wrong
            // field stay set, and the instant is refused from then on even if there were none.
            if (fieldValuePairs.length % 2 != 0) {
                throw new IllegalArgumentException();
            }
            refuseAfterInstant();
            fieldsGiven = true;
            for (int i = 0; i < fieldValuePairs.length; i += 2) {
                checkField(fieldValuePairs[i]);
                record(fieldValuePairs[i], fieldValuePairs[i + 1]);
            }
            return this;
        }

        /** This message and the next method's are the JVM's (tests/fixtures/CalendarBuilders.java). */
        private static void checkField(int field) {
            if (field < 0 || field >= FIELD_COUNT) {
                throw new IllegalArgumentException("field is invalid");
            }
        }

        private void refuseAfterInstant() {
            if (instantSet) {
                throw new IllegalStateException("instant has been set");
            }
        }

        private void record(int field, int value) {
            fieldsGiven = true;
            if (field == YEAR) {
                weekDate = false;
            }
            moveToLast(field, value);
        }

        private void moveToLast(int field, int value) {
            int at = 0;
            while (at < count && order[at] != field) {
                at++;
            }
            if (at < count) {
                System.arraycopy(order, at + 1, order, at, count - at - 1);
            } else {
                count++;
            }
            order[count - 1] = field;
            values[field] = value;
        }

        public Builder setDate(int year, int month, int dayOfMonth) {
            return setFields(YEAR, year, MONTH, month, DAY_OF_MONTH, dayOfMonth);
        }

        public Builder setTimeOfDay(int hourOfDay, int minute, int second) {
            return setTimeOfDay(hourOfDay, minute, second, 0);
        }

        public Builder setTimeOfDay(int hourOfDay, int minute, int second, int millis) {
            return setFields(HOUR_OF_DAY, hourOfDay, MINUTE, minute, SECOND, second, MILLISECOND, millis);
        }

        /**
         * Nothing is checked until {@code build}, as a later set can still replace the week or the
         * weekday. Unlike the field setters this is accepted after an instant, which it replaces.
         * Both by probe (tests/fixtures/CalendarBuilders.java).
         */
        public Builder setWeekDate(int weekYear, int weekOfYear, int dayOfWeek) {
            instantSet = false;
            fieldsGiven = true;
            weekDate = true;
            this.weekYear = weekYear;
            moveToLast(WEEK_OF_YEAR, weekOfYear);
            moveToLast(DAY_OF_WEEK, dayOfWeek);
            return this;
        }

        public Builder setTimeZone(TimeZone zone) {
            this.zone = Objects.requireNonNull(zone);
            return this;
        }

        public Builder setLenient(boolean lenient) {
            this.lenient = lenient;
            return this;
        }

        /** {@code gregory}, its alias {@code gregorian}, {@code iso8601}, {@code buddhist} or {@code japanese}. */
        public Builder setCalendarType(String type) {
            Objects.requireNonNull(type);
            String known = switch (type) {
                case "gregory", "gregorian" -> GREGORY;
                case "iso8601", "buddhist", "japanese" -> type;
                default -> throw new IllegalArgumentException("unknown calendar type: " + type);
            };
            if (this.type != null && !this.type.equals(known)) {
                throw new IllegalStateException("calendar type override");
            }
            this.type = known;
            return this;
        }

        public Builder setLocale(Locale locale) {
            this.locale = Objects.requireNonNull(locale);
            return this;
        }

        public Builder setWeekDefinition(int firstDayOfWeek, int minimalDaysInFirstWeek) {
            if (firstDayOfWeek < SUNDAY || firstDayOfWeek > SATURDAY || minimalDaysInFirstWeek < 1
                    || minimalDaysInFirstWeek > 7) {
                throw new IllegalArgumentException();
            }
            this.firstDayOfWeek = firstDayOfWeek;
            this.minimalDaysInFirstWeek = minimalDaysInFirstWeek;
            return this;
        }

        public Calendar build() {
            Locale buildLocale = locale != null ? locale : Locale.getDefault(Locale.Category.FORMAT);
            TimeZone buildZone = zone != null ? zone : TimeZone.getDefault();
            Calendar calendar;
            if (type == null) {
                calendar = getInstance(buildZone, buildLocale);
            } else if (type.equals(GREGORY) || type.equals(ISO8601)) {
                calendar = new GregorianCalendar(buildZone, buildLocale);
                if (type.equals(ISO8601)) {
                    ((GregorianCalendar) calendar).setGregorianChange(new Date(Long.MIN_VALUE));
                    calendar.setFirstDayOfWeek(MONDAY);
                    calendar.setMinimalDaysInFirstWeek(4);
                }
            } else {
                throw LocaleSupport.missing("The calendar type " + type + " is not in this build", buildLocale);
            }
            calendar.setLenient(lenient);
            if (firstDayOfWeek != 0 && !ISO8601.equals(type)) {
                calendar.setFirstDayOfWeek(firstDayOfWeek);
                calendar.setMinimalDaysInFirstWeek(minimalDaysInFirstWeek);
            }
            calendar.clear();
            if (instantSet) {
                calendar.setTimeInMillis(instant);
            } else if (fieldsGiven) {
                for (int i = 0; i < count; i++) {
                    int field = order[i];
                    // setWeekDate takes these two, and would first resolve them in another year.
                    if (!weekDate || field != WEEK_OF_YEAR && field != DAY_OF_WEEK) {
                        calendar.set(field, values[field]);
                    }
                }
                if (weekDate) {
                    calendar.setWeekDate(weekYear, values[WEEK_OF_YEAR], values[DAY_OF_WEEK]);
                }
                // Refuses bad fields here when strict, and leaves every field computed, so that a
                // later set on the calendar outranks everything given to the builder.
                calendar.complete();
            }
            // With nothing given, the calendar has no field set at all, unlike after setFields().
            return calendar;
        }
    }
}
