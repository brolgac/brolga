import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.FormatStyle;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAccessor;
import java.time.zone.ZoneOffsetTransition;
import java.time.zone.ZoneRules;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

// The zone names (z and v) java.time prints in the four locales that have them: every available ID's short
// and full names in winter, in summer, in its last daylight time and in the generic form; which
// of those a value without an instant gets; the styles and zones that print an ID; and the
// instants at which the JDK's choice departs from the zone's rules. Under ZONETEXT_STEP=n only
// every nth ID gets its lines.
public class TimeZoneText {
    static final Locale[] LOCALES = {Locale.ROOT, Locale.ENGLISH, Locale.US, Locale.UK};

    static void show(String label, ZoneId zone, TemporalAccessor value) {
        StringBuilder line = new StringBuilder(label).append(' ').append(zone);
        for (Locale locale : LOCALES) {
            line.append(" | ").append(DateTimeFormatter.ofPattern("z, zzzz, v, vvvv", locale).withZone(zone).format(value));
        }
        System.out.println(line);
    }

    /** A day after the zone's last transition into daylight time, or null if it never had one. */
    static Instant lastDaylight(ZoneRules rules) {
        List<ZoneOffsetTransition> transitions = rules.getTransitions();
        for (int i = transitions.size() - 1; i >= 0; i--) {
            Instant after = transitions.get(i).getInstant().plusSeconds(86400);
            if (rules.isDaylightSavings(after)) {
                return after;
            }
        }
        return null;
    }

    static void everyZone(int step) {
        List<String> ids = new ArrayList<>(ZoneId.getAvailableZoneIds());
        Collections.sort(ids);
        System.out.println("zones " + ids.size());
        Instant[] samples = {
            Instant.parse("2025-01-15T12:00:00Z"), Instant.parse("2025-07-15T12:00:00Z"),
            Instant.parse("2027-01-15T12:00:00Z"),
        };
        for (Locale locale : LOCALES) {
            System.out.println("== " + locale);
            DateTimeFormatter names = DateTimeFormatter.ofPattern("z, zzzz, v, vvvv", locale);
            for (int i = 0; i < ids.size(); i += step) {
                ZoneId zone = ZoneId.of(ids.get(i));
                StringBuilder line = new StringBuilder(ids.get(i));
                for (Instant sample : samples) {
                    line.append(" | ").append(names.format(sample.atZone(zone)));
                }
                Instant daylight = lastDaylight(zone.getRules());
                if (daylight != null) {
                    line.append(" | ").append(names.format(daylight.atZone(zone)));
                }
                line.append(" | ").append(zone.getDisplayName(TextStyle.SHORT, locale))
                        .append(", ").append(zone.getDisplayName(TextStyle.FULL, locale));
                System.out.println(line);
            }
        }
    }

    public static void main(String[] args) {
        everyZone(Integer.parseInt(System.getenv().getOrDefault("ZONETEXT_STEP", "1")));

        System.out.println("== values without an instant");
        for (String id : new String[] {"Europe/Paris", "America/Vancouver", "Asia/Tokyo", "Europe/London", "UTC", "GMT"}) {
            ZoneId zone = ZoneId.of(id);
            show("summer", zone, LocalDateTime.of(2025, 7, 15, 12, 0));
            show("winter", zone, LocalDateTime.of(2025, 1, 15, 12, 0));
            show("gap", zone, LocalDateTime.of(2025, 3, 30, 2, 30));
            show("overlap", zone, LocalDateTime.of(2025, 10, 26, 2, 30));
            show("date", zone, LocalDate.of(2025, 7, 15));
            show("time", zone, LocalTime.of(12, 0));
            show("instant", zone, Instant.parse("2025-07-15T12:00:00Z"));
        }

        System.out.println("== zones that print their IDs");
        for (String id : new String[] {"Z", "+02:00", "-03:30:15", "UT", "UT+1", "UTC+02", "GMT-05:30", "Etc/GMT+3", "Etc/UTC"}) {
            ZoneId zone = ZoneId.of(id);
            show("instant", zone, Instant.parse("2025-07-15T12:00:00Z"));
        }

        System.out.println("== styles");
        ZonedDateTime paris = ZonedDateTime.of(2025, 7, 15, 12, 0, 0, 0, ZoneId.of("Europe/Paris"));
        for (TextStyle style : TextStyle.values()) {
            StringBuilder line = new StringBuilder(style.toString());
            for (Locale locale : LOCALES) {
                line.append(" | ").append(new DateTimeFormatterBuilder().appendZoneText(style).toFormatter(locale).format(paris));
            }
            System.out.println(line + " | " + paris.getZone().getDisplayName(style, Locale.US));
        }
        for (TextStyle style : TextStyle.values()) {
            StringBuilder line = new StringBuilder("generic " + style);
            for (Locale locale : LOCALES) {
                line.append(" | ").append(new DateTimeFormatterBuilder().appendGenericZoneText(style).toFormatter(locale).format(paris));
            }
            System.out.println(line);
        }
        for (FormatStyle style : FormatStyle.values()) {
            for (Locale locale : LOCALES) {
                System.out.println(style + " " + DateTimeFormatter.ofLocalizedDateTime(style).withLocale(locale).format(paris));
                System.out.println(style + " " + DateTimeFormatter.ofLocalizedTime(style).withLocale(locale).format(paris));
            }
        }
        System.out.println(DateTimeFormatter.ofPattern("z zz zzz zzzz", Locale.US).format(paris));
        System.out.println(DateTimeFormatter.ofPattern("v vvvv zzzz v", Locale.US).format(paris));
        System.out.println(DateTimeFormatter.ofPattern("v", Locale.US).withZone(ZoneId.of("Asia/Tokyo")).format(LocalDateTime.of(2024, 7, 1, 0, 0)));
        for (String bad : new String[] {"vv", "vvv", "vvvvv"}) {
            try {
                DateTimeFormatter.ofPattern(bad);
            } catch (IllegalArgumentException e) {
                System.out.println(bad + " " + e.getMessage());
            }
        }

        System.out.println("== parsing generic names");
        String[][] parses = {
            {"v", "PT"}, {"v", "PST"}, {"v", "PDT"}, {"v", "Pacific Time"}, {"vvvv", "Pacific Time"},
            {"vvvv", "Pacific Standard Time"}, {"vvvv", "PT"}, {"z", "PT"}, {"z", "Pacific Time"},
            {"zzzz", "Pacific Time"}, {"v", "ET"}, {"v", "GMT"}, {"v", "UTC"}, {"vvvv", "London Time"},
            {"v", "London Time"}, {"vvvv", "Central European Time"}, {"v", "CET"}, {"v", "America/New_York"},
            {"v", "+05:00"}, {"vvvv", "Kolkata Time"}, {"v", "IST"}, {"v", "JT"}, {"v", "AET"},
            {"vvvv", "Coordinated Universal Time"}, {"vvvv", "Greenwich Mean Time"}, {"v", "Z"},
            {"v", "GMT+01:00"}, {"vvvv", "Europe/Paris"},
        };
        for (Locale locale : new Locale[] {Locale.ENGLISH, Locale.US}) {
            for (String[] parse : parses) {
                String result;
                try {
                    result = String.valueOf(DateTimeFormatter.ofPattern(parse[0], locale).parse(parse[1])
                            .query(java.time.temporal.TemporalQueries.zone()));
                } catch (java.time.format.DateTimeParseException e) {
                    result = e.getMessage();
                }
                System.out.println(locale + " " + parse[0] + " <- " + parse[1] + " = " + result);
            }
        }

        System.out.println("== the JDK's departures from the rules");
        // Canada's permanent summer time, Inuvik in the 1970s and Dublin in 1916, a second either side.
        String[][] edges = {
            {"America/Vancouver", "2026-11-01T09:00:00Z"}, {"Canada/Pacific", "2026-11-01T09:00:00Z"},
            {"America/Edmonton", "2026-11-01T08:00:00Z"}, {"America/Yellowknife", "2026-11-01T08:00:00Z"},
            {"Canada/Mountain", "2026-11-01T08:00:00Z"}, {"America/Inuvik", "2026-11-01T08:00:00Z"},
            {"America/Winnipeg", "2026-11-01T07:00:00Z"}, {"America/Rainy_River", "2026-11-01T07:00:00Z"},
            {"Canada/Central", "2026-11-01T07:00:00Z"},
            {"America/Inuvik", "1972-04-30T10:00:00Z"}, {"America/Inuvik", "1975-07-01T00:00:00Z"},
            {"America/Inuvik", "1978-10-29T09:00:00Z"},
            {"Europe/Dublin", "1916-05-21T02:25:21Z"}, {"Europe/Dublin", "1916-10-01T02:25:21Z"},
            {"Eire", "1916-05-21T02:25:21Z"}, {"Eire", "1916-10-01T02:25:21Z"},
        };
        for (String[] edge : edges) {
            ZoneId zone = ZoneId.of(edge[0]);
            Instant at = Instant.parse(edge[1]);
            show("before " + edge[1], zone, at.minusSeconds(1));
            show("from " + edge[1], zone, at);
        }
        // A local date-time in the same spans follows the rules.
        show("local", ZoneId.of("America/Vancouver"), LocalDateTime.of(2027, 1, 15, 12, 0));
        show("local", ZoneId.of("America/Winnipeg"), LocalDateTime.of(2030, 7, 15, 12, 0));
        show("local", ZoneId.of("America/Inuvik"), LocalDateTime.of(1975, 7, 1, 12, 0));
        show("local", ZoneId.of("Europe/Dublin"), LocalDateTime.of(1916, 7, 1, 12, 0));
    }
}
