import java.time.Instant;
import java.time.LocalTime;
import java.time.Month;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.zone.ZoneOffsetTransition;
import java.time.zone.ZoneOffsetTransitionRule;
import java.time.zone.ZoneRules;
import java.time.zone.ZoneRulesProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.function.Supplier;

// Region zones: every zone ID's rules, as one checksum line per zone, then the full rules of
// zones with unusual shapes, gaps and overlaps, and zone ID parsing.
public class TimeZones {
    static void show(String label, Supplier<Object> step) {
        try {
            System.out.println(label + ": " + step.get());
        } catch (RuntimeException e) {
            System.out.println(label + ": threw " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    static long hash;

    static void mix(long value) {
        hash = hash * 1_000_003 + value;
    }

    static void mix(ZoneOffsetTransition t) {
        mix(t == null ? -1 : t.toEpochSecond());
        mix(t == null ? -1 : t.getOffsetAfter().getTotalSeconds());
    }

    // Offsets, standard offsets, saving and the neighbouring transitions at each month start from
    // 1900 to 2100 and one second each side of every transition from 1800; local-time offsets
    // and transitions at each month start.
    static String zone(String id) {
        ZoneRules r = ZoneId.of(id).getRules();
        hash = 17;
        long from = LocalDateTime.of(1800, 1, 1, 0, 0).toEpochSecond(ZoneOffset.UTC);
        long to = LocalDateTime.of(2100, 1, 1, 0, 0).toEpochSecond(ZoneOffset.UTC);
        TreeSet<Long> points = new TreeSet<>();
        for (LocalDateTime m = LocalDateTime.of(1900, 1, 1, 0, 0); m.getYear() < 2100; m = m.plusMonths(1)) {
            points.add(m.toEpochSecond(ZoneOffset.UTC));
            ZoneOffset local = r.getOffset(m);
            mix(local.getTotalSeconds());
            mix(r.getValidOffsets(m).size());
            mix(r.getTransition(m));
        }
        int crossed = 0;
        for (ZoneOffsetTransition t = r.nextTransition(Instant.ofEpochSecond(from)); t != null && t.toEpochSecond() < to;
                t = r.nextTransition(t.getInstant())) {
            points.add(t.toEpochSecond() - 1);
            points.add(t.toEpochSecond());
            crossed++;
        }
        for (long p : points) {
            Instant i = Instant.ofEpochSecond(p);
            mix(r.getOffset(i).getTotalSeconds());
            mix(r.getStandardOffset(i).getTotalSeconds());
            mix(r.isDaylightSavings(i) ? 1 : 0);
            mix(r.getDaylightSavings(i).getSeconds());
            mix(r.nextTransition(i));
            mix(r.previousTransition(i));
        }
        return "transitions " + r.getTransitions().size() + " rules " + r.getTransitionRules().size() + " crossed "
                + crossed + " fixed " + r.isFixedOffset() + " hash " + Long.toHexString(hash);
    }

    static String detail(String id) {
        ZoneRules r = ZoneId.of(id).getRules();
        List<ZoneOffsetTransition> all = r.getTransitions();
        List<ZoneOffsetTransition> ends = new ArrayList<>(all.subList(0, Math.min(3, all.size())));
        ends.addAll(all.subList(Math.max(3, all.size() - 3), all.size()));
        Instant at = Instant.parse("2025-07-01T00:00:00Z");
        return ends + " rules " + r.getTransitionRules() + " july 2025 " + r.getOffset(at) + "/" + r.getStandardOffset(at)
                + "/" + r.getDaylightSavings(at) + " next " + r.nextTransition(at) + " previous " + r.previousTransition(at);
    }

    public static void main(String[] args) {
        TreeSet<String> ids = new TreeSet<>(ZoneId.getAvailableZoneIds());
        show("ids", () -> ids.size() + " first " + ids.first() + " last " + ids.last()
                + " has " + ids.contains("America/Buenos_Aires") + ids.contains("US/Pacific") + ids.contains("EST")
                + ids.contains("UTC") + ids.contains("GMT") + ids.contains("Z") + ids.contains("GMT+5"));
        show("versions", () -> ZoneRulesProvider.getVersions("Europe/Paris").keySet());
        show("versions modifiable", () -> {
            java.util.NavigableMap<String, ZoneRules> m = ZoneRulesProvider.getVersions("Europe/Paris");
            m.put("x", null);
            return m.keySet() + " " + ZoneRulesProvider.getVersions("Europe/Paris").keySet();
        });
        show("versions unknown", () -> ZoneRulesProvider.getVersions("Mars/Base"));
        show("rules unknown", () -> ZoneRulesProvider.getRules("Mars/Base", false));

        // TIMEZONES_STEP=n checks every nth zone. The test sets it under GC stress, where every
        // allocation collects.
        String step = System.getenv("TIMEZONES_STEP");
        int every = step == null ? 1 : Integer.parseInt(step);
        int index = 0;
        for (String id : ids) {
            if (index++ % every == 0) {
                show("zone " + id, () -> zone(id));
            }
        }

        for (String id : new String[] {"Europe/London", "America/New_York", "Australia/Lord_Howe", "Europe/Dublin",
                "Africa/Casablanca", "Asia/Kathmandu", "Pacific/Apia", "America/Sao_Paulo", "Antarctica/Troll",
                "Africa/Windhoek", "Europe/Moscow", "America/Godthab", "EST", "Etc/GMT-14", "UTC"}) {
            show("detail " + id, () -> detail(id));
        }

        ZoneId ny = ZoneId.of("America/New_York");
        LocalDateTime gap = LocalDateTime.of(2024, 3, 10, 2, 30);
        LocalDateTime overlap = LocalDateTime.of(2024, 11, 3, 1, 30);
        show("gap", () -> ZonedDateTime.of(gap, ny) + " " + ny.getRules().getTransition(gap) + " "
                + ny.getRules().getValidOffsets(gap));
        show("gap strict", () -> ZonedDateTime.ofStrict(gap, ZoneOffset.ofHours(-5), ny));
        show("overlap", () -> ZonedDateTime.of(overlap, ny) + " " + ZonedDateTime.of(overlap, ny).withLaterOffsetAtOverlap()
                + " " + ZonedDateTime.of(overlap, ny).withLaterOffsetAtOverlap().withEarlierOffsetAtOverlap()
                + " " + ny.getRules().getValidOffsets(overlap));
        show("overlap preferred", () -> ZonedDateTime.ofLocal(overlap, ny, ZoneOffset.ofHours(-5)));
        show("across", () -> ZonedDateTime.of(LocalDateTime.of(2024, 3, 10, 1, 30), ny).plusHours(1) + " "
                + ZonedDateTime.of(LocalDateTime.of(2024, 3, 9, 2, 30), ny).plusDays(1));
        show("format", () -> ZonedDateTime.of(overlap, ny).format(DateTimeFormatter.ISO_ZONED_DATE_TIME) + " "
                + ZonedDateTime.parse("2024-03-10T02:30-05:00[America/New_York]") + " "
                + ZonedDateTime.parse("2024-11-03T01:30-04:00[America/New_York]"));
        show("instant", () -> Instant.parse("2024-06-01T12:00:00Z").atZone(ZoneId.of("Asia/Kolkata")) + " "
                + Instant.parse("1900-01-01T00:00:00Z").atZone(ZoneId.of("Europe/Amsterdam")) + " "
                + Instant.parse("2300-06-01T00:00:00Z").atZone(ZoneId.of("Europe/Paris")));

        for (String id : new String[] {"Europe/Paris", "europe/paris", "Mars/Base", "UTC+01:00", "GMT+1", "UT-05:30",
                "Etc/GMT+5", "EST", "SystemV/EST5", "US/Pacific-New", "Z", "+05:30", "UTC", "Etc/UTC", ""}) {
            show("of " + id, () -> {
                ZoneId z = ZoneId.of(id);
                return z + " " + z.getClass().getSimpleName() + " " + z.normalized() + " " + z.getRules().isFixedOffset();
            });
        }
        // tests/probes/ZoneIdPrefixedOffsets.java and ZoneOffsetRanges.java
        for (String id : new String[] {"GMT+19:00", "UT-5:3", "UTC+05:30:60", "GMT+", "UT+19", "GMT-18:00:01"}) {
            show("prefixed " + id, () -> {
                try {
                    return ZoneId.of(id);
                } catch (java.time.DateTimeException e) {
                    return e.getMessage() + " / cause " + e.getCause().getMessage();
                }
            });
        }
        show("offset minutes", () -> ZoneOffset.of("+05:60"));
        show("offset seconds", () -> ZoneOffset.ofHoursMinutesSeconds(0, 0, -60));
        show("short ids", () -> ZoneId.of("EST", ZoneId.SHORT_IDS) + " " + ZoneId.of("PST", ZoneId.SHORT_IDS) + " "
                + ZoneId.of("CTT", ZoneId.SHORT_IDS));

        builtRules();

        // Registration is all or nothing: a provider with one taken ID registers none of its IDs.
        show("register taken", () -> {
            try {
                ZoneRulesProvider.registerProvider(new TestProvider("Test/New", "Europe/Paris"));
                return "registered";
            } catch (java.time.zone.ZoneRulesException e) {
                return e.getMessage();
            }
        });
        show("register new", () -> {
            ZoneRulesProvider.registerProvider(new TestProvider("Test/Second", "Test/Third"));
            return ZoneId.of("Test/Third").getRules().getOffset(Instant.EPOCH);
        });
        show("registered ids", () -> ZoneRulesProvider.getAvailableZoneIds().contains("Test/New") + " "
                + ZoneRulesProvider.getAvailableZoneIds().contains("Test/Second"));
        show("taken id unknown", () -> ZoneId.of("Test/New"));
    }

    static final class TestProvider extends ZoneRulesProvider {
        private final java.util.Set<String> ids;

        TestProvider(String... ids) {
            this.ids = new java.util.LinkedHashSet<>(List.of(ids));
        }

        @Override
        protected java.util.Set<String> provideZoneIds() {
            return ids;
        }

        @Override
        protected ZoneRules provideRules(String id, boolean forCaching) {
            return ZoneRules.of(ZoneOffset.ofHours(3));
        }

        @Override
        protected java.util.NavigableMap<String, ZoneRules> provideVersions(String id) {
            return new java.util.TreeMap<>();
        }

        @Override
        public String toString() {
            return "TestProvider" + ids;
        }
    }

    // Rules built with ZoneRules.of: last rules without history, which never apply, 16 last
    // rules, and equality and hashing against fixed rules.
    static void builtRules() {
        ZoneOffset utc = ZoneOffset.UTC;
        ZoneOffset one = ZoneOffset.ofHours(1);
        ZoneOffsetTransitionRule spring = ZoneOffsetTransitionRule.of(Month.MARCH, 1, null, LocalTime.MIDNIGHT, false,
                ZoneOffsetTransitionRule.TimeDefinition.STANDARD, utc, utc, one);
        ZoneOffsetTransitionRule autumn = ZoneOffsetTransitionRule.of(Month.OCTOBER, 25, null, LocalTime.of(1, 0), false,
                ZoneOffsetTransitionRule.TimeDefinition.UTC, utc, one, utc);
        ZoneOffsetTransition standard = ZoneOffsetTransition.of(LocalDateTime.of(1980, 1, 1, 0, 0), utc, one);
        ZoneOffsetTransition first = ZoneOffsetTransition.of(LocalDateTime.of(1990, 1, 1, 0, 0), utc, one);
        ZoneRules fixedUtc = ZoneRules.of(utc);
        java.util.Map<String, ZoneRules> shapes = new java.util.LinkedHashMap<>();
        shapes.put("one rule", ZoneRules.of(utc, utc, List.of(), List.of(), List.of(spring)));
        shapes.put("two rules", ZoneRules.of(utc, utc, List.of(), List.of(), List.of(spring, autumn)));
        shapes.put("wall +1 two rules", ZoneRules.of(utc, one, List.of(), List.of(), List.of(spring, autumn)));
        shapes.put("standard only", ZoneRules.of(utc, utc, List.of(standard), List.of(), List.of()));
        shapes.put("standard and rules", ZoneRules.of(utc, utc, List.of(standard), List.of(), List.of(spring, autumn)));
        shapes.put("empty", ZoneRules.of(utc, utc, List.of(), List.of(), List.of()));
        shapes.put("standard +1 empty", ZoneRules.of(one, utc, List.of(), List.of(), List.of()));
        shapes.put("history and rules", ZoneRules.of(utc, utc, List.of(), List.of(first), List.of(spring, autumn)));
        for (java.util.Map.Entry<String, ZoneRules> e : shapes.entrySet()) {
            ZoneRules r = e.getValue();
            show("built " + e.getKey(), () -> {
                StringBuilder sb = new StringBuilder(r.toString()).append(" fixed ").append(r.isFixedOffset())
                        .append(" equals fixed ").append(r.equals(fixedUtc)).append(' ').append(fixedUtc.equals(r))
                        .append(" same hash ").append(r.hashCode() == fixedUtc.hashCode())
                        .append(" transitions ").append(r.getTransitions().size())
                        .append(" rules ").append(r.getTransitionRules().size());
                for (String at : new String[] {"1960-06-01T00:00:00Z", "1970-06-01T00:00:00Z", "1995-06-01T00:00:00Z",
                        "2024-07-01T00:00:00Z", "2024-10-25T00:30:00Z"}) {
                    Instant i = Instant.parse(at);
                    sb.append(" | ").append(at).append(' ').append(r.getOffset(i)).append(' ').append(r.getStandardOffset(i))
                            .append(' ').append(r.getDaylightSavings(i)).append(' ').append(r.nextTransition(i))
                            .append(' ').append(r.previousTransition(i));
                }
                for (String at : new String[] {"1970-03-01T00:30", "1995-03-01T00:30", "1995-10-25T01:30", "2024-07-01T00:00"}) {
                    LocalDateTime t = LocalDateTime.parse(at);
                    sb.append(" | ").append(at).append(' ').append(r.getOffset(t)).append(' ').append(r.getValidOffsets(t))
                            .append(' ').append(r.getTransition(t));
                }
                return sb;
            });
        }
        show("built equal rules", () -> {
            ZoneRules a = ZoneRules.of(utc, utc, List.of(), List.of(), List.of(spring));
            ZoneRules b = ZoneRules.of(utc, utc, List.of(), List.of(), List.of(spring));
            return a.equals(b) + " " + (a.hashCode() == b.hashCode());
        });
        show("built fixed in a set", () -> new java.util.HashSet<>(java.util.Set.of(fixedUtc))
                .contains(ZoneRules.of(utc, utc, List.of(), List.of(), List.of())) + " "
                + new java.util.HashSet<>(java.util.Set.of(ZoneRules.of(one))).contains(ZoneRules.of(one, one, List.of(), List.of(), List.of())));
        for (int n : new int[] {15, 16, 17}) {
            show("built " + n + " last rules", () -> ZoneRules.of(utc, utc, List.of(), List.of(first),
                    java.util.Collections.nCopies(n, spring)).getTransitionRules().size());
            show("built " + n + " last rules no history", () -> ZoneRules.of(utc, utc, List.of(), List.of(),
                    java.util.Collections.nCopies(n, spring)).getOffset(Instant.EPOCH));
        }
    }
}
