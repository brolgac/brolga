package brolga.internal;

/**
 * One rule set of the zone table, as {@code ZoneRules.of} takes it, with offsets in seconds and
 * transitions in seconds since 1970. {@code standardOffsets} and {@code offsets} hold the offset
 * before the first transition and then the one after each. {@code rules} holds {@link #RULE}
 * numbers for each yearly rule. The arrays are shared and must not be changed.
 */
public record ZoneData(long[] standardTransitions, int[] standardOffsets, long[] transitions, int[] offsets,
        int[] rules) {
    /** Where a rule's numbers are, from its first: the arguments of {@code ZoneOffsetTransitionRule.of}. */
    public static final int MONTH = 0;
    public static final int DAY = 1;
    /** 1 for Monday to 7 for Sunday, or 0 for none. */
    public static final int WEEKDAY = 2;
    /** The second of the day. */
    public static final int TIME = 3;
    public static final int END_OF_DAY = 4;
    /** The ordinal of the {@code TimeDefinition}: UTC, wall, standard. */
    public static final int DEFINITION = 5;
    public static final int STANDARD = 6;
    public static final int BEFORE = 7;
    public static final int AFTER = 8;
    public static final int RULE = 9;
}
