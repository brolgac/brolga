package java.util;

import java.time.Instant;
import java.time.zone.ZoneOffsetTransition;
import java.time.zone.ZoneOffsetTransitionRule;
import java.time.zone.ZoneRules;

/**
 * The zone of a region ID, or of a three-letter ID with its region's rules. Probes of the JDK
 * (tests/fixtures/UtilTimeZones.java) settle how it differs from the region's {@link ZoneRules}:
 *
 * <ul>
 * <li>Before 1900-01-01T00:00Z the offset is the raw offset and no daylight saving time applies.
 * <li>The raw offset is the standard offset when the zone is made.
 * <li>The daylight saving amount is the largest one the zone's transition rules give, and the zone
 * uses daylight saving time when it has transition rules.
 * </ul>
 */
final class RegionTimeZone extends TimeZone {
    /** 1900-01-01T00:00Z. */
    private static final long RULES_START = -2_208_988_800_000L;

    private final ZoneRules rules;
    private final int standardOffset;

    /** What setRawOffset moved every offset by. */
    private int shift;

    RegionTimeZone(String id, ZoneRules rules) {
        setID(id);
        this.rules = rules;
        standardOffset = rules.getStandardOffset(Instant.now()).getTotalSeconds() * 1000;
    }

    @Override
    public int getOffset(long date) {
        int offset = date < RULES_START ? standardOffset : rules.getOffset(Instant.ofEpochMilli(date)).getTotalSeconds() * 1000;
        return offset + shift;
    }

    /** The offset at the instant whose local standard time the arguments give. */
    @Override
    public int getOffset(int era, int year, int month, int day, int dayOfWeek, int milliseconds) {
        return getOffset(TimeZone.fieldsToMillis(era, year, month, day, dayOfWeek, milliseconds) - getRawOffset());
    }

    /** The rules' standard offset from 1900 on, as on the JDK by probe across every zone. */
    @Override
    int standardOffset(long date) {
        return date < RULES_START ? getRawOffset() : rules.getStandardOffset(Instant.ofEpochMilli(date)).getTotalSeconds() * 1000 + shift;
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
        int savings = 0;
        for (ZoneOffsetTransitionRule rule : rules.getTransitionRules()) {
            int amount = rule.getOffsetAfter().getTotalSeconds() - rule.getStandardOffset().getTotalSeconds();
            savings = Math.max(savings, amount * 1000);
        }
        return savings;
    }

    @Override
    public boolean useDaylightTime() {
        return !rules.getTransitionRules().isEmpty();
    }

    @Override
    public boolean observesDaylightTime() {
        return useDaylightTime() || rules.isDaylightSavings(Instant.now());
    }

    @Override
    public boolean inDaylightTime(Date date) {
        long time = date.getTime();
        return time >= RULES_START && rules.isDaylightSavings(Instant.ofEpochMilli(time));
    }

    @Override
    Object offsetsFrom1900() {
        List<ZoneOffsetTransition> transitions = new ArrayList<>();
        for (ZoneOffsetTransition transition : rules.getTransitions()) {
            if (transition.toEpochSecond() * 1000 >= RULES_START) {
                transitions.add(transition);
            }
        }
        return List.of(getOffset(RULES_START), transitions, rules.getTransitionRules(), getRawOffset());
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof RegionTimeZone zone && getID().equals(zone.getID())
                && getRawOffset() == zone.getRawOffset() && rules.equals(zone.rules);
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
