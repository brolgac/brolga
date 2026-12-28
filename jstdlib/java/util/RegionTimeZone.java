package java.util;

import brolga.internal.ZoneData;

/**
 * The zone of a region ID, or of a three-letter ID with its region's rules. It computes from the
 * zone table's numbers: the listed transitions, and after the last of them the yearly rules, read
 * as {@code java.time.zone.ZoneOffsetTransitionRule} documents them. Probes of the JDK
 * (tests/fixtures/UtilTimeZones.java) settle how it differs from the region's {@code ZoneRules}:
 *
 * <ul>
 * <li>Before 1900-01-01T00:00Z the offset is the raw offset and no daylight saving time applies.
 * <li>The raw offset is the standard offset when the zone is made.
 * <li>The daylight saving amount is the largest one the zone's transition rules give, and the zone
 * uses daylight saving time when it has transition rules.
 * <li>After {@code setRawOffset} moves the zone by some amount, every change comes that much later: the
 * zone answers for an instant as the table does that much earlier, plus the amount
 * (tests/fixtures/UtilZoneShift.java).
 * </ul>
 */
final class RegionTimeZone extends TimeZone {
    /** 1900-01-01T00:00Z. */
    private static final long RULES_START = -2_208_988_800_000L;

    private static final long DAY_SECONDS = 86_400;

    /** The mean length of a Gregorian year. */
    private static final long YEAR_SECONDS = 31_556_952;

    private final ZoneData data;
    private final int standardOffset;

    /** What setRawOffset moved every offset and change by. */
    private int shift;

    RegionTimeZone(String id, ZoneData data) {
        setID(id);
        this.data = data;
        standardOffset = standardSeconds(Math.floorDiv(System.currentTimeMillis(), 1000L)) * 1000;
    }

    /** How many of the ascending transitions are at or before the second. */
    private static int passed(long[] transitions, long second) {
        int at = Arrays.binarySearch(transitions, second);
        return at >= 0 ? at + 1 : -at - 1;
    }

    private int standardSeconds(long second) {
        return data.standardOffsets()[passed(data.standardTransitions(), second)];
    }

    /** The offset in seconds that the table gives at a second since 1970. */
    private int offsetSeconds(long second) {
        long[] listed = data.transitions();
        int passed = passed(listed, second);
        int offset = data.offsets()[passed];
        int[] rules = data.rules();
        if (passed < listed.length || rules.length == 0) {
            return offset;
        }
        // The latest yearly transition after the listed ones. The year is off by one at most, and
        // a year's transitions can fall just outside it, so look from two back to one ahead.
        long latest = listed.length == 0 ? Long.MIN_VALUE : listed[listed.length - 1];
        long year = 1970 + Math.floorDiv(second, YEAR_SECONDS);
        for (long y = year - 2; y <= year + 1; y++) {
            for (int rule = 0; rule < rules.length; rule += ZoneData.RULE) {
                long transition = transition(rules, rule, y);
                if (transition > latest && transition <= second) {
                    latest = transition;
                    offset = rules[rule + ZoneData.AFTER];
                }
            }
        }
        return offset;
    }

    /**
     * The second at which a rule changes the offset in a year. A positive day is the first that the
     * weekday may fall on, and a negative one, counted from the month's end, the last. The time is
     * in UTC, in the offset before the change or in standard time, as the rule says.
     */
    private static long transition(int[] rules, int rule, long year) {
        int month = rules[rule + ZoneData.MONTH];
        int day = rules[rule + ZoneData.DAY];
        int weekday = rules[rule + ZoneData.WEEKDAY];
        long date = LegacyCalendar.gregorianDay(year, month)
                + (day < 0 ? LegacyCalendar.gregorianMonthLength(year, month - 1) + day : day - 1);
        if (weekday != 0) {
            // 1970-01-01 was a Thursday, weekday 4.
            long ahead = Math.floorMod(weekday - 4 - date, 7L);
            date += day < 0 && ahead != 0 ? ahead - 7 : ahead;
        }
        long local = (date + rules[rule + ZoneData.END_OF_DAY]) * DAY_SECONDS + rules[rule + ZoneData.TIME];
        return switch (rules[rule + ZoneData.DEFINITION]) {
            case 0 -> local;
            case 1 -> local - rules[rule + ZoneData.BEFORE];
            default -> local - rules[rule + ZoneData.STANDARD];
        };
    }

    /** The instant at which the table has what this zone has at {@code date}. */
    private long unshifted(long date) {
        long at = date - shift;
        // Past either end of a long, the end itself answers.
        return ((date ^ shift) & (date ^ at)) < 0 ? date : at;
    }

    /** The offset the table gives, before any shift. */
    private int tableOffset(long date) {
        return date < RULES_START ? standardOffset : offsetSeconds(Math.floorDiv(date, 1000L)) * 1000;
    }

    @Override
    public int getOffset(long date) {
        return tableOffset(unshifted(date)) + shift;
    }

    /**
     * The offset at the instant the arguments give, read in the standard time the zone had when it
     * was made: by probe, setRawOffset does not change how they are read.
     */
    @Override
    public int getOffset(int era, int year, int month, int day, int dayOfWeek, int milliseconds) {
        return getOffset(TimeZone.fieldsToMillis(era, year, month, day, dayOfWeek, milliseconds) - standardOffset);
    }

    @Override
    int localOffset(long utc) {
        return tableOffset(utc) + shift;
    }

    /** By probe, a local time gives the instant that the unmoved zone gives for it less the shift. */
    @Override
    long localToUtc(long local) {
        long wall = local - shift;
        long after = tableOffset(wall + DAY_SECONDS * 1000);
        if (tableOffset(wall - after) == after) {
            return wall - after;
        }
        return wall - tableOffset(wall - DAY_SECONDS * 1000);
    }

    /** The table's standard offset from 1900 on, as on the JDK by probe across every zone. */
    @Override
    int standardOffset(long date) {
        long at = unshifted(date);
        return at < RULES_START ? getRawOffset() : standardSeconds(Math.floorDiv(at, 1000L)) * 1000 + shift;
    }

    @Override
    public void setRawOffset(int offsetMillis) {
        shift = offsetMillis - standardOffset;
    }

    @Override
    public int getRawOffset() {
        return standardOffset + shift;
    }

    @Override
    public int getDSTSavings() {
        int[] rules = data.rules();
        int savings = 0;
        for (int rule = 0; rule < rules.length; rule += ZoneData.RULE) {
            savings = Math.max(savings, (rules[rule + ZoneData.AFTER] - rules[rule + ZoneData.STANDARD]) * 1000);
        }
        return savings;
    }

    @Override
    public boolean useDaylightTime() {
        return data.rules().length != 0;
    }

    @Override
    public boolean observesDaylightTime() {
        return useDaylightTime() || saving(Math.floorDiv(System.currentTimeMillis(), 1000L));
    }

    @Override
    public boolean inDaylightTime(Date date) {
        long time = unshifted(date.getTime());
        return time >= RULES_START && saving(Math.floorDiv(time, 1000L));
    }

    /** As {@code ZoneRules.isDaylightSavings} documents: the offset is not the standard one. */
    private boolean saving(long second) {
        return offsetSeconds(second) != standardSeconds(second);
    }

    @Override
    long[] offsetsFrom1900() {
        long[] listed = data.transitions();
        int[] offsets = data.offsets();
        int[] rules = data.rules();
        // The first transition that the shift leaves at 1900 or later.
        int from = passed(listed, Math.floorDiv(RULES_START - shift - 1, 1000L));
        int transitions = listed.length - from;
        // Yearly rules come with the shift, which moves the changes they make.
        long[] numbers = new long[4 + 3 * transitions + (rules.length == 0 ? 0 : rules.length + 1)];
        numbers[0] = getOffset(RULES_START);
        numbers[1] = getRawOffset();
        numbers[2] = transitions;
        numbers[3] = rules.length / ZoneData.RULE;
        int to = 4;
        for (int i = from; i < listed.length; i++) {
            numbers[to++] = listed[i] * 1000 + shift;
            numbers[to++] = offsets[i] * 1000 + shift;
            numbers[to++] = offsets[i + 1] * 1000 + shift;
        }
        if (rules.length != 0) {
            for (int number : rules) {
                numbers[to++] = number;
            }
            numbers[to] = shift;
        }
        return numbers;
    }

    /** IDs with one rule set share its data, so most equal zones are told without their lists. */
    @Override
    public boolean equals(Object other) {
        if (other instanceof RegionTimeZone zone && data == zone.data) {
            return getID().equals(zone.getID()) && shift == zone.shift && standardOffset == zone.standardOffset;
        }
        return equalsZone(other);
    }

    @Override
    public int hashCode() {
        return getID().hashCode() ^ getRawOffset();
    }

    @Override
    String __jrtShortName(Date date, int offset) {
        return __jrtListedShortName(inDaylightTime(date));
    }
}
