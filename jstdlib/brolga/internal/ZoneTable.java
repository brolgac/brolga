package brolga.internal;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * The IANA time zone database, from the table the runtime carries. scripts/zone_table.py
 * builds that table from the database's source files and documents its layout. Each rule set is in
 * the form the JDK's Serialized Form page gives for {@code ZoneRules.writeReplace}, after the type
 * byte. This is the one reader of those sets: it gives {@link ZoneData}, in numbers, so that
 * reading a zone links no {@code java.time} class. A set is read on first use and kept.
 *
 * <p>The built-in {@code ZoneRulesProvider} reads its zones from here. So do {@code TimeZone} and
 * the default zone, which on the JDK know only these zones: reading them here leaves
 * {@code ZoneRulesProvider} uninitialized, so the class path's providers load when
 * {@code java.time} first needs them and never serve a {@code TimeZone}.
 */
public final class ZoneTable {
    private static final byte[] TABLE;
    private static final String VERSION;

    /** Where each zone's rule set starts in the table. */
    private static final Map<String, Integer> STARTS = new HashMap<>();
    /** The sets read so far, by where they start: IDs with one set share it. */
    private static final Map<Integer, ZoneData> SETS = new HashMap<>();

    static {
        TABLE = new byte[size()];
        copy(TABLE);
        Reader in = new Reader(TABLE, 0);
        VERSION = in.ascii();
        int[] setStarts = new int[in.u16()];
        for (int i = 0; i < setStarts.length; i++) {
            int length = in.i32();
            setStarts[i] = in.at;
            in.at += length;
        }
        for (int i = in.u16(); i > 0; i--) {
            String id = in.ascii();
            STARTS.put(id, setStarts[in.u16()]);
        }
    }

    private ZoneTable() {
    }

    private static native int size();

    private static native void copy(byte[] out);

    /** The tz version of the table, such as 2026f. */
    public static String version() {
        return VERSION;
    }

    /** The zone IDs, in a view that cannot be changed. */
    public static Set<String> ids() {
        return Collections.unmodifiableSet(STARTS.keySet());
    }

    /** The rule set of a zone, or null when the table has no such zone. */
    public static ZoneData data(String zoneId) {
        Integer start = STARTS.get(zoneId);
        if (start == null) {
            return null;
        }
        ZoneData data = SETS.get(start);
        if (data == null) {
            data = new Reader(TABLE, start).zoneData();
            SETS.put(start, data);
        }
        return data;
    }

    /**
     * The standard offset in seconds of a zone the table has, at an instant, as its rules'
     * {@code getStandardOffset} gives it. It reads the table without keeping the set, so a
     * query over every zone stays cheap.
     */
    public static int standardOffsetSeconds(String zoneId, long epochSecond) {
        Integer start = STARTS.get(zoneId);
        if (start == null) {
            throw new IllegalArgumentException("no zone " + zoneId);
        }
        return new Reader(TABLE, start).standardOffsetAt(epochSecond);
    }

    /** Big-endian reads from the table, as {@code DataInput} gives them. */
    private static final class Reader {
        private final byte[] bytes;
        private int at;

        Reader(byte[] bytes, int at) {
            this.bytes = bytes;
            this.at = at;
        }

        int u8() {
            return bytes[at++] & 0xFF;
        }

        int u16() {
            return (u8() << 8) | u8();
        }

        int i32() {
            return (u16() << 16) | u16();
        }

        long i64() {
            return ((long) i32() << 32) | (i32() & 0xFFFFFFFFL);
        }

        String ascii() {
            int length = u8();
            char[] chars = new char[length];
            for (int i = 0; i < length; i++) {
                chars[i] = (char) u8();
            }
            return new String(chars);
        }

        // Each count is written once, before the transitions. The offsets after them number one
        // more, a base offset and the offset after each transition, because every set in the
        // table reads to its end that way (tests/probes/ZoneTableLayout.py).
        ZoneData zoneData() {
            long[] standardTransitions = epochSeconds(i32());
            int[] standardOffsets = offsets(standardTransitions.length + 1);
            long[] transitions = epochSeconds(i32());
            int[] offsets = offsets(transitions.length + 1);
            int[] rules = new int[u8() * ZoneData.RULE];
            for (int at = 0; at < rules.length; at += ZoneData.RULE) {
                rule(rules, at);
            }
            return new ZoneData(standardTransitions, standardOffsets, transitions, offsets, rules);
        }

        // The offset after the last standard transition at or before the instant, or the base
        // offset before the first, as StandardZoneRules.getStandardOffset finds it.
        int standardOffsetAt(long instant) {
            int count = i32();
            int last = -1;
            for (int i = 0; i < count; i++) {
                if (epochSecond() <= instant) {
                    last = i;
                }
            }
            int seconds = 0;
            for (int i = 0; i <= last + 1; i++) {
                seconds = offsetSeconds();
            }
            return seconds;
        }

        // writeEpochSec: three bytes holding (epochSec + 4575744000) / 900, or 255 and the long.
        long[] epochSeconds(int count) {
            long[] seconds = new long[count];
            for (int i = 0; i < count; i++) {
                seconds[i] = epochSecond();
            }
            return seconds;
        }

        long epochSecond() {
            int first = u8();
            return first == 255 ? i64() : ((first << 16) | u16()) * 900L - 4575744000L;
        }

        // writeOffset: a signed byte of quarter hours, or 127 and the int of seconds.
        int[] offsets(int count) {
            int[] offsets = new int[count];
            for (int i = 0; i < count; i++) {
                offsets[i] = offsetSeconds();
            }
            return offsets;
        }

        int offsetSeconds() {
            int quarters = (byte) u8();
            return quarters == 127 ? i32() : quarters * 900;
        }

        // A rule as the Serialized Form page gives ZoneOffsetTransitionRule.writeReplace, without
        // the type byte (tests/probes/ZoneTableLayout.py): an int of packed fields, then an int
        // for each field that holds its "written in full" value.
        void rule(int[] to, int at) {
            int packed = i32();
            to[at + ZoneData.MONTH] = packed >>> 28;
            // The day of the month is stored plus 32, and may count back from the month's end.
            to[at + ZoneData.DAY] = (packed >>> 22 & 0x3F) - 32;
            to[at + ZoneData.WEEKDAY] = packed >>> 19 & 7;
            // An hour of the day, 24 for the midnight that ends the day, 31 for seconds in full.
            int hour = packed >>> 14 & 0x1F;
            to[at + ZoneData.END_OF_DAY] = hour == 24 ? 1 : 0;
            to[at + ZoneData.DEFINITION] = packed >>> 12 & 3;
            // Quarter hours plus 128, or 255 for seconds in full.
            int standardCode = packed >>> 4 & 0xFF;

            // The ints follow in this order.
            to[at + ZoneData.TIME] = hour == 31 ? i32() : hour == 24 ? 0 : hour * 3600;
            int standard = standardCode == 255 ? i32() : (standardCode - 128) * 900;
            to[at + ZoneData.STANDARD] = standard;
            to[at + ZoneData.BEFORE] = wallOffset(packed >>> 2 & 3, standard);
            to[at + ZoneData.AFTER] = wallOffset(packed & 3, standard);
        }

        // The offset before or after a rule's transition: half hours ahead of standard time, or 3
        // for the offset's seconds in full.
        private int wallOffset(int halfHours, int standard) {
            return halfHours == 3 ? i32() : standard + halfHours * 1800;
        }
    }
}
