import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.TimeZone;

/**
 * Zones after setRawOffset, on both sides of every change they make, up to 2099, and which renamed
 * zones are equal. Each zone and shift gives one line with a hash for each way of asking. With two
 * arguments, a part and a number of parts, it takes every so many zones; without, it takes all.
 */
public class UtilZoneShift {
    private static final long HOUR = 3_600_000;
    private static final long DAY = 24 * HOUR;
    /** East and west, north and south, with and without yearly rules, and offsets with seconds. */
    private static final String[] ZONES = {
        "America/New_York", "PST", "Europe/Paris", "Europe/Dublin", "Australia/Sydney", "Australia/Lord_Howe",
        "Asia/Tokyo", "Asia/Kolkata", "America/Sao_Paulo", "America/Argentina/Buenos_Aires", "Africa/Cairo",
        "Africa/Monrovia", "Etc/GMT+2", "GMT+05:30",
    };
    private static final int[] SHIFTS = {
        (int) HOUR, (int) -HOUR, (int) HOUR / 2, (int) -HOUR / 2, (int) DAY, (int) -DAY, 1500,
    };

    private static long offsets;
    private static long fields;
    private static long calendar;
    private static long local;

    public static void main(String[] args) {
        int part = args.length > 0 ? Integer.parseInt(args[0]) : 0;
        int parts = args.length > 1 ? Integer.parseInt(args[1]) : 1;
        for (int i = part; i < ZONES.length; i += parts) {
            String id = ZONES[i];
            TimeZone zone = TimeZone.getTimeZone(id);
            List<Long> changes = changes(id);
            for (int shift : SHIFTS) {
                TimeZone moved = (TimeZone) zone.clone();
                moved.setRawOffset(zone.getRawOffset() + shift);
                walk(id + " " + shift, moved, changes, shift);
                System.out.println("  unmoved=" + (zone.getRawOffset() == TimeZone.getTimeZone(id).getRawOffset())
                        + " same=" + moved.hasSameRules(zone) + " equals=" + moved.equals(zone));

                TimeZone copy = (TimeZone) moved.clone();
                System.out.println("  clone " + copy.equals(moved) + (copy.hashCode() == moved.hashCode())
                        + copy.hasSameRules(moved) + " " + copy.getRawOffset());
                copy.setRawOffset(zone.getRawOffset() - shift);
                System.out.println("  twice " + copy.equals(moved) + " " + moved.getRawOffset());
                walk(id + " then " + -shift, copy, changes, -shift);
                copy.setRawOffset(zone.getRawOffset());
                System.out.println("  back " + copy.equals(zone) + copy.hasSameRules(zone));
                walk(id + " back", copy, changes, 0);
            }
            dates(zone, changes);
        }
        pairs(part, parts);
    }

    /** The unmoved zone's changes: every listed one, and the yearly ones of a few years. */
    private static List<Long> changes(String id) {
        List<Long> changes = new ArrayList<>();
        changes.add(-2_208_988_800_000L);
        for (int year : new int[] {1899, 1900, 1950, 2026, 2037, 2038, 2099}) {
            changes.add(LocalDate.of(year, 7, 1).toEpochDay() * DAY);
        }
        if (id.startsWith("GMT")) {
            return changes;
        }
        var rules = ZoneId.of(id, ZoneId.SHORT_IDS).getRules();
        for (var transition : rules.getTransitions()) {
            if (transition.toEpochSecond() < 4_000_000_000L) {
                changes.add(transition.toEpochSecond() * 1000);
            }
        }
        for (var rule : rules.getTransitionRules()) {
            for (int year : new int[] {2026, 2037, 2038, 2099}) {
                changes.add(rule.createTransition(year).toEpochSecond() * 1000);
            }
        }
        return changes;
    }

    private static void walk(String label, TimeZone zone, List<Long> changes, int shift) {
        offsets = fields = calendar = local = 0;
        GregorianCalendar at = new GregorianCalendar(zone);
        for (long change : changes) {
            for (long base : new long[] {change, change + shift, change + 2L * shift, change - shift}) {
                for (long time = base - 1; time <= base + 1; time++) {
                    ask(zone, at, time);
                }
                ask(zone, at, base - HOUR);
                ask(zone, at, base + HOUR);
            }
        }
        System.out.println(label + " offsets=" + Long.toHexString(offsets) + " fields=" + Long.toHexString(fields)
                + " calendar=" + Long.toHexString(calendar) + " local=" + Long.toHexString(local)
                + " raw=" + zone.getRawOffset() + " savings=" + zone.getDSTSavings()
                + " uses=" + zone.useDaylightTime() + " observes=" + zone.observesDaylightTime());
    }

    private static void ask(TimeZone zone, GregorianCalendar at, long time) {
        offsets = mix(mix(offsets, zone.getOffset(time)), zone.inDaylightTime(new Date(time)) ? 1 : 0);

        at.setTimeInMillis(time);
        calendar = mix(mix(calendar, at.get(Calendar.ZONE_OFFSET)), at.get(Calendar.DST_OFFSET));
        calendar = mix(mix(calendar, at.get(Calendar.DAY_OF_MONTH)), at.get(Calendar.HOUR_OF_DAY));

        // The same numbers read as a local time.
        LocalDateTime wall = LocalDateTime.ofEpochSecond(Math.floorDiv(time, 1000L), 0, ZoneOffset.UTC);
        int millis = (int) Math.floorMod(time, DAY);
        int month = wall.getMonthValue() - 1;
        fields = mix(fields, zone.getOffset(GregorianCalendar.AD, wall.getYear(), month, wall.getDayOfMonth(),
                wall.getDayOfWeek().getValue() % 7 + 1, millis));
        at.clear();
        at.set(wall.getYear(), month, wall.getDayOfMonth(), wall.getHour(), wall.getMinute(), wall.getSecond());
        local = mix(local, at.getTimeInMillis());
        for (int field : new int[] {Calendar.HOUR_OF_DAY, Calendar.DATE}) {
            GregorianCalendar added = (GregorianCalendar) at.clone();
            added.add(field, 1);
            local = mix(local, added.getTimeInMillis());
        }
        GregorianCalendar rolled = (GregorianCalendar) at.clone();
        rolled.roll(Calendar.DATE, -1);
        local = mix(local, rolled.getTimeInMillis());
    }

    /** Date's local time constructor and fields under a moved default zone. */
    @SuppressWarnings("deprecation")
    private static void dates(TimeZone zone, List<Long> changes) {
        for (int shift : SHIFTS) {
            TimeZone moved = (TimeZone) zone.clone();
            moved.setRawOffset(zone.getRawOffset() + shift);
            TimeZone.setDefault(moved);
            long hash = 0;
            for (long change : changes) {
                for (long time : new long[] {change - HOUR, change, change + shift, change + HOUR}) {
                    LocalDateTime wall = LocalDateTime.ofEpochSecond(Math.floorDiv(time, 1000L), 0, ZoneOffset.UTC);
                    Date date = new Date(wall.getYear() - 1900, wall.getMonthValue() - 1, wall.getDayOfMonth(),
                            wall.getHour(), wall.getMinute(), wall.getSecond());
                    hash = mix(mix(mix(hash, date.getTime()), date.getHours()), date.getTimezoneOffset());
                }
            }
            System.out.println(zone.getID() + " default " + shift + " " + Long.toHexString(hash));
        }
    }

    /** Which zones are equal once they share an ID: every available one, some moved, and custom ones. */
    private static void pairs(int part, int parts) {
        String[] ids = TimeZone.getAvailableIDs();
        Arrays.sort(ids);
        List<TimeZone> zones = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (int i = part; i < ids.length; i += parts) {
            add(zones, names, ids[i], 0);
        }
        for (String id : new String[] {"GMT", "Etc/GMT+1", "Etc/GMT-10", "Europe/London", "America/New_York",
                "Asia/Tokyo"}) {
            add(zones, names, id, (int) HOUR);
            add(zones, names, id, (int) -HOUR);
        }
        for (String id : new String[] {"GMT+00:00", "GMT+01:00", "GMT-02:00", "GMT+10:00"}) {
            add(zones, names, id, 0);
        }
        for (int i = 0; i < zones.size(); i++) {
            StringBuilder equal = new StringBuilder();
            for (int j = 0; j < i; j++) {
                TimeZone a = zones.get(i);
                TimeZone b = zones.get(j);
                boolean equals = a.equals(b);
                if (equals != b.equals(a) || equals != a.hasSameRules(b) || equals && a.hashCode() != b.hashCode()) {
                    equal.append(" DISAGREES:").append(names.get(j));
                } else if (equals) {
                    equal.append(' ').append(names.get(j));
                }
            }
            if (!equal.isEmpty()) {
                System.out.println("equal " + names.get(i) + ":" + equal);
            }
        }
    }

    private static void add(List<TimeZone> zones, List<String> names, String id, int shift) {
        TimeZone zone = TimeZone.getTimeZone(id);
        if (shift != 0) {
            zone.setRawOffset(zone.getRawOffset() + shift);
        }
        zone.setID("X");
        zones.add(zone);
        names.add(id + (shift == 0 ? "" : "@" + shift));
    }

    private static long mix(long hash, long value) {
        return hash * 1_000_003 + value;
    }
}
