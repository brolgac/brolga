package tp;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.LocalDate;
import java.time.chrono.Chronology;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.Locale;
import java.util.TimeZone;
import java.time.zone.ZoneRulesProvider;
import java.util.TreeSet;

/**
 * Looks up chronologies and zones that the class path's service files list. Run with the
 * `good` folder, the `broken` folder or neither on the class path.
 */
public class Main {
    interface Call {
        Object get();
    }

    static void show(String label, Call call) {
        System.out.println(label);
        try {
            System.out.println("  = " + call.get());
        } catch (Throwable e) {
            StringBuilder line = new StringBuilder("  threw");
            for (Throwable t = e; t != null; t = t.getCause()) {
                line.append(" | ").append(t.getClass().getName()).append(": ").append(t.getMessage());
            }
            System.out.println(line);
        }
    }

    static Object chronologies() {
        TreeSet<String> names = new TreeSet<>();
        for (Chronology chronology : Chronology.getAvailableChronologies()) {
            if (!chronology.getId().equals("Hijrah-umalqura")) {
                names.add(chronology.getClass().getName() + " " + chronology.getId());
            }
        }
        return names;
    }

    public static void main(String[] args) {
        show("TimeZone default", () -> TimeZone.getDefault().hasSameRules(TimeZone.getDefault()));
        show("TimeZone Test/Zone", () -> TimeZone.getTimeZone("Test/Zone").getID());
        show("TimeZone Paris", () -> TimeZone.getTimeZone("Europe/Paris").getRawOffset());
        show("of ISO", () -> Chronology.of("ISO").getClass().getName());
        show("of buddhist", () -> Chronology.of("buddhist").getId());
        show("of TestCal", () -> Chronology.of("TestCal").getId());
        show("of testcal", () -> Chronology.of("testcal").getId());
        show("a new instance per call", () -> Chronology.of("TestCal") != Chronology.of("TestCal"));
        show("equal instances", () -> Chronology.of("TestCal").equals(Chronology.of("TestCal")));
        show("of shared", () -> Chronology.of("shared").getId());
        show("of second", () -> Chronology.of("second").getId());
        show("of Bad", () -> Chronology.of("Bad").getId());
        show("of Nope", () -> Chronology.of("Nope").getId());
        show("available", Main::chronologies);

        show("offset", () -> ZoneOffset.of("+01:00"));
        show("of Paris", () -> ZoneId.of("Europe/Paris").getRules().getOffset(Instant.EPOCH));
        show("of Test/Zone", () -> ZoneId.of("Test/Zone").getRules());
        show("of Test/Zone again", () -> ZoneId.of("Test/Zone").getRules().getOffset(Instant.EPOCH));
        show("listed", () -> ZoneId.getAvailableZoneIds().contains("Test/Zone")
                + " " + ZoneId.getAvailableZoneIds().contains("Test/Other"));
        show("versions", () -> ZoneRulesProvider.getVersions("Test/Zone").keySet());
        show("of Nope/Zone", () -> ZoneId.of("Nope/Zone"));
        show("of Paris again", () -> ZoneId.of("Europe/Paris").getId());

        eras();
    }

    /** Era text of chronologies that are not built in, chosen by their calendar type. */
    static void eras() {
        String[] patterns = {"G", "GGGG", "GGGGG"};
        Locale[] locales = {Locale.ROOT, Locale.US, Locale.JAPAN, Locale.GERMANY};
        DatedCal dated = new DatedCal("dated");
        for (int year : new int[] {1990, 2020}) {
            for (Locale locale : locales) {
                for (String pattern : patterns) {
                    show("dated " + year + " " + pattern + " " + locale,
                            () -> DateTimeFormatter.ofPattern(pattern, locale).format(dated.date(LocalDate.of(year, 3, 4))));
                }
            }
        }
        show("dated withChronology", () -> DateTimeFormatter.ofPattern("G yyyy", Locale.US)
                .withChronology(dated).format(LocalDate.of(2020, 3, 4)));
        for (String type : new String[] {"japanese", "buddhist", "roc", "islamic-umalqura", "iso8601"}) {
            DatedCal chronology = new DatedCal(type);
            for (Locale locale : new Locale[] {Locale.ROOT, Locale.US}) {
                StringBuilder line = new StringBuilder();
                for (int era = -1; era <= 6; era++) {
                    for (String pattern : patterns) {
                        line.append(" ").append(era).append(pattern).append("=[")
                                .append(DateTimeFormatter.ofPattern(pattern, locale).format(DatedDate.withEra(chronology, era)))
                                .append("]");
                    }
                }
                show(type + " " + locale, line::toString);
            }
        }
        for (CalEra era : CalEra.values()) {
            for (TextStyle style : TextStyle.values()) {
                show("display " + era + " " + style, () -> era.getDisplayName(style, Locale.US));
            }
        }
    }
}
