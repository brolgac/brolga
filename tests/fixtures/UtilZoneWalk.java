import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.zone.ZoneOffsetTransition;
import java.time.zone.ZoneRules;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.TimeZone;

/**
 * What TimeZone says of every available ID, as one line with a hash per zone. With two arguments, a
 * part and a number of parts, it takes every so many zones; without, it takes all. A line also counts
 * where, from 1900 on, TimeZone and the same ID's ZoneRules differ on an offset or on daylight saving.
 */
public class UtilZoneWalk {
    private static long hash;
    private static int disagreements;
    private static ZoneRules rules;

    public static void main(String[] args) {
        int part = args.length > 0 ? Integer.parseInt(args[0]) : 0;
        int parts = args.length > 1 ? Integer.parseInt(args[1]) : 1;
        String[] ids = TimeZone.getAvailableIDs();
        Arrays.sort(ids);
        TimeZone[] zones = new TimeZone[ids.length];
        for (int i = 0; i < ids.length; i++) {
            zones[i] = TimeZone.getTimeZone(ids[i]);
        }
        for (int i = part; i < ids.length; i += parts) {
            walk(ids, zones, i);
        }
        System.out.println(ids.length);
    }

    private static void walk(String[] ids, TimeZone[] zones, int index) {
        String id = ids[index];
        TimeZone zone = zones[index];
        rules = ZoneId.of(id, ZoneId.SHORT_IDS).getRules();
        // Past 2099 the JDK leaves these zones' own rules, a listed difference (decision 0062).
        boolean pinned = id.equals("Asia/Gaza") || id.equals("Asia/Hebron") || id.equals("Africa/Windhoek");
        int lastYear = pinned ? 2099 : 2150;
        GregorianCalendar calendar = new GregorianCalendar(zone);
        hash = 0;
        disagreements = 0;
        for (ZoneOffsetTransition transition : rules.getTransitions()) {
            around(zone, calendar, transition.toEpochSecond() * 1000);
        }
        for (int year = 1850; year <= lastYear; year++) {
            for (var rule : rules.getTransitionRules()) {
                around(zone, calendar, rule.createTransition(year).toEpochSecond() * 1000);
            }
            for (int month = 1; month <= 10; month += 3) {
                at(zone, LocalDateTime.of(year, month, month == 1 ? 1 : 15, 0, 0).toEpochSecond(ZoneOffset.UTC) * 1000);
            }
            add(zone.getOffset(GregorianCalendar.AD, year, Calendar.JULY, 1, Calendar.MONDAY, 3_600_000));
        }
        add(zone.getOffset(Long.MIN_VALUE));
        add(pinned ? 0 : zone.getOffset(Long.MAX_VALUE / 4));
        add(zone.inDaylightTime(new Date(Long.MIN_VALUE)) ? 1 : 0);

        int same = 0;
        while (!zone.hasSameRules(zones[same])) {
            same++;
        }
        int alike = 0;
        for (TimeZone other : zones) {
            alike += zone.hasSameRules(other) ? 1 : 0;
        }
        System.out.println(id + " " + Long.toHexString(hash)
                + " raw=" + zone.getRawOffset()
                + " savings=" + zone.getDSTSavings()
                + " uses=" + zone.useDaylightTime()
                + " observes=" + zone.observesDaylightTime()
                + " first=" + ids[same] + " alike=" + alike
                + " disagree=" + disagreements);
    }

    private static void around(TimeZone zone, Calendar calendar, long instant) {
        for (long time = instant - 1; time <= instant + 1; time++) {
            at(zone, time);
            calendar.setTimeInMillis(time);
            add(calendar.get(Calendar.ZONE_OFFSET));
            add(calendar.get(Calendar.DST_OFFSET));
        }
    }

    private static void at(TimeZone zone, long time) {
        int offset = zone.getOffset(time);
        boolean daylight = zone.inDaylightTime(new Date(time));
        add(offset);
        add(daylight ? 1 : 0);
        Instant instant = Instant.ofEpochMilli(time);
        if (time >= -2_208_988_800_000L && (offset != rules.getOffset(instant).getTotalSeconds() * 1000
                || daylight != rules.isDaylightSavings(instant))) {
            disagreements++;
        }
    }

    private static void add(long value) {
        hash = hash * 1_000_003 + value;
    }
}
