import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.zone.ZoneOffsetTransition;
import java.time.zone.ZoneRules;
import java.util.Arrays;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.Set;
import java.util.TimeZone;
import java.util.TreeSet;

// Every zone ID's rules and java.util.TimeZone from 2100 to 3000, in sample years: centuries that
// are and are not leap years, the years after them, and the last years. Per year: each
// transition, with its gap or overlap and the offsets a millisecond each side; and at the first
// and last second of the year, and at noon on the 15th of January and July, the offset, the
// standard offset and daylight saving. TimeZone gives its offset from instants and from date
// fields at the same points. One line per ID, as hashes. Under TZ3000_STEP=n only every nth ID
// gets its line.
//
// Gaza, Hebron and Windhoek leave the zone rules after 2100 in the JVM's TimeZone (decision
// 0062's pinned differences), so for those three only the rules are compared.
@SuppressWarnings("deprecation")
public class TimeZonesTo3000 {
    static final int[] YEARS = {2100, 2101, 2104, 2199, 2200, 2300, 2400, 2401, 2500, 2799, 2999, 3000};
    static final Set<String> PINNED = Set.of("Africa/Windhoek", "Asia/Gaza", "Asia/Hebron");

    static long rulesHash;
    static long zoneHash;

    static void rules(long value) {
        rulesHash = rulesHash * 1_000_003 + value;
    }

    static void zone(long value) {
        zoneHash = zoneHash * 1_000_003 + value;
    }

    static void rulesAt(ZoneRules rules, long epochSecond) {
        Instant at = Instant.ofEpochSecond(epochSecond);
        rules(rules.getOffset(at).getTotalSeconds());
        rules(rules.getStandardOffset(at).getTotalSeconds());
        rules(rules.isDaylightSavings(at) ? 1 : 0);
        rules(rules.getDaylightSavings(at).getSeconds());
    }

    static void zoneAt(TimeZone tz, long millis) {
        zone(tz.getOffset(millis));
        zone(tz.inDaylightTime(new Date(millis)) ? 1 : 0);
    }

    // The offset TimeZone gives for local date fields: noon, and the local time of a transition.
    static void zoneFields(TimeZone tz, LocalDateTime local) {
        LocalDate date = local.toLocalDate();
        int dayOfWeek = date.getDayOfWeek().getValue() % 7 + 1;
        int millis = local.toLocalTime().toSecondOfDay() * 1000;
        zone(tz.getOffset(GregorianCalendar.AD, date.getYear(), date.getMonthValue() - 1,
                date.getDayOfMonth(), dayOfWeek, millis));
    }

    static void year(ZoneRules rules, TimeZone tz, int y) {
        long start = LocalDateTime.of(y, 1, 1, 0, 0).toEpochSecond(ZoneOffset.UTC);
        long end = LocalDateTime.of(y + 1, 1, 1, 0, 0).toEpochSecond(ZoneOffset.UTC);
        for (long s : new long[] {start, end - 1,
                LocalDateTime.of(y, 1, 15, 12, 0).toEpochSecond(ZoneOffset.UTC),
                LocalDateTime.of(y, 7, 15, 12, 0).toEpochSecond(ZoneOffset.UTC)}) {
            rulesAt(rules, s);
            if (tz != null) {
                zoneAt(tz, s * 1000);
            }
        }
        if (tz != null) {
            zoneFields(tz, LocalDateTime.of(y, 1, 15, 12, 0));
            zoneFields(tz, LocalDateTime.of(y, 7, 15, 12, 0));
        }
        int count = 0;
        for (ZoneOffsetTransition t = rules.nextTransition(Instant.ofEpochSecond(start - 1));
                t != null && t.toEpochSecond() < end; t = rules.nextTransition(t.getInstant())) {
            count++;
            rules(t.toEpochSecond());
            rules(t.getOffsetBefore().getTotalSeconds());
            rules(t.getOffsetAfter().getTotalSeconds());
            rules(t.isGap() ? 1 : 0);
            rules(rules.getValidOffsets(t.getDateTimeBefore()).size());
            rulesAt(rules, t.toEpochSecond() - 1);
            rulesAt(rules, t.toEpochSecond());
            if (tz != null) {
                zoneAt(tz, t.toEpochSecond() * 1000 - 1);
                zoneAt(tz, t.toEpochSecond() * 1000);
                zoneFields(tz, t.getDateTimeBefore());
                zoneFields(tz, t.getDateTimeAfter());
            }
        }
        rules(count);
    }

    public static void main(String[] args) {
        int step = Integer.parseInt(System.getenv().getOrDefault("TZ3000_STEP", "1"));
        Set<String> zoneIds = ZoneId.getAvailableZoneIds();
        Set<String> timeZoneIds = new TreeSet<>(Arrays.asList(TimeZone.getAvailableIDs()));
        TreeSet<String> ids = new TreeSet<>(zoneIds);
        ids.addAll(timeZoneIds);
        System.out.println("ids: " + ids.size() + " (" + zoneIds.size() + " ZoneId, "
                + timeZoneIds.size() + " TimeZone)");
        int index = 0;
        int changing = 0;
        for (String id : ids) {
            TimeZone tz = timeZoneIds.contains(id) ? TimeZone.getTimeZone(id) : null;
            ZoneRules rules = zoneIds.contains(id) ? ZoneId.of(id).getRules() : tz.toZoneId().getRules();
            long last = LocalDateTime.of(3000, 1, 1, 0, 0).toEpochSecond(ZoneOffset.UTC);
            ZoneOffsetTransition in3000 = rules.nextTransition(Instant.ofEpochSecond(last - 1));
            if (in3000 != null && in3000.toEpochSecond() < last + 366L * 86400) {
                changing++;
            }
            if (index++ % step != 0) {
                continue;
            }
            rulesHash = 17;
            zoneHash = 17;
            TimeZone compared = PINNED.contains(id) ? null : tz;
            for (int y : YEARS) {
                year(rules, compared, y);
            }
            String zonePart = tz == null ? "no TimeZone" : compared == null ? "pinned" : "tz=" + zoneHash;
            System.out.println(id + " rules=" + rulesHash + " " + zonePart);
        }
        System.out.println("zones that change clocks in 3000: " + changing);
    }
}
