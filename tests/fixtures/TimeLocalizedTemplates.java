import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.chrono.Chronology;
import java.time.chrono.IsoChronology;
import java.time.chrono.JapaneseChronology;
import java.time.chrono.MinguoChronology;
import java.time.chrono.ThaiBuddhistChronology;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.function.Supplier;

// The requested templates of DateTimeFormatter.ofLocalizedPattern in the root locale, English, US
// English and British English: the pattern every template resolves to, over every combination of a
// small set of letters and widths and a seeded sample of wider ones, for each kind of chronology;
// then formatting and parsing with the patterns; then the exceptions. Under TEMPLATE_STEP=n only
// every nth template of the sweeps is resolved.
public class TimeLocalizedTemplates {
    static final Locale[] LOCALES = {Locale.ROOT, Locale.ENGLISH, Locale.US, Locale.UK};
    static final Chronology[] CHRONOLOGIES = {
        IsoChronology.INSTANCE, JapaneseChronology.INSTANCE, ThaiBuddhistChronology.INSTANCE,
        MinguoChronology.INSTANCE,
    };

    static final String[][] SMALL = {
        {"", "G"}, {"", "y"}, {"", "Q", "QQQ"}, {"", "M", "MMM", "MMMM"}, {"", "w"}, {"", "E"}, {"", "d"}, {"", "B"},
        {"", "h", "H", "j"}, {"", "m"}, {"", "s"}, {"", "v", "z"},
    };
    static final String[][] WIDE = {
        {"", "", "G", "GG", "GGGG", "GGGGG"}, {"", "y", "yy", "yyy", "yyyy", "yyyyy"},
        {"", "", "Q", "QQ", "QQQ", "QQQQ", "QQQQQ"}, {"", "M", "MM", "MMM", "MMMM", "MMMMM"}, {"", "", "", "w", "ww"},
        {"", "", "E", "EE", "EEE", "EEEE", "EEEEE"}, {"", "d", "dd"}, {"", "", "B", "BBBB", "BBBBB"},
        {"", "", "h", "hh", "H", "HH", "j", "jj", "C", "CC", "hH"}, {"", "m", "mm"}, {"", "s", "ss"},
        {"", "", "v", "vv", "vvvv", "z", "zz", "zzzz", "vz"},
    };

    static String resolve(String template, Locale locale, Chronology chronology) {
        try {
            return DateTimeFormatterBuilder.getLocalizedDateTimePattern(template, chronology, locale);
        } catch (DateTimeException e) {
            return "!unresolved";
        } catch (IllegalArgumentException e) {
            return "!invalid";
        }
    }

    static List<String> sweepTemplates(int step) {
        Set<String> templates = new LinkedHashSet<>();
        int[] index = new int[SMALL.length];
        int seen = 0;
        while (true) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < SMALL.length; i++) {
                sb.append(SMALL[i][index[i]]);
            }
            if (sb.length() > 0 && seen++ % step == 0) {
                templates.add(sb.toString());
            }
            int k = SMALL.length - 1;
            while (k >= 0 && ++index[k] == SMALL[k].length) {
                index[k] = 0;
                k--;
            }
            if (k < 0) {
                break;
            }
        }
        Random random = new Random(99);
        for (int i = 0; i < 15000; i++) {
            StringBuilder sb = new StringBuilder();
            for (String[] group : WIDE) {
                sb.append(random.nextInt(100) < 70 ? group[random.nextInt(group.length)] : "");
            }
            if (sb.length() > 0 && i % step == 0) {
                templates.add(sb.toString());
            }
        }
        for (String[] group : WIDE) {
            for (String letters : group) {
                if (!letters.isEmpty()) {
                    templates.add(letters);
                }
            }
        }
        return new ArrayList<>(templates);
    }

    static void sweep(int step) {
        List<String> templates = sweepTemplates(step);
        System.out.println("templates " + templates.size());
        int[][] failures = new int[LOCALES.length][2];
        int chronologyDifferences = 0;
        int usDifferences = 0;
        for (String template : templates) {
            String[] patterns = new String[LOCALES.length];
            boolean any = false;
            for (int l = 0; l < LOCALES.length; l++) {
                patterns[l] = resolve(template, LOCALES[l], IsoChronology.INSTANCE);
                if (patterns[l].equals("!unresolved")) {
                    failures[l][0]++;
                } else if (patterns[l].equals("!invalid")) {
                    failures[l][1]++;
                } else {
                    any = true;
                }
            }
            if (!patterns[1].equals(patterns[2])) {
                usDifferences++;
            }
            if (any) {
                System.out.println(template + " | " + String.join(" | ", patterns));
                for (Chronology chronology : CHRONOLOGIES) {
                    for (int l = 0; l < LOCALES.length; l++) {
                        if (!resolve(template, LOCALES[l], chronology).equals(patterns[l])) {
                            chronologyDifferences++;
                        }
                    }
                }
            }
        }
        for (int l = 0; l < LOCALES.length; l++) {
            System.out.println("locale '" + LOCALES[l] + "' unresolved " + failures[l][0] + " invalid " + failures[l][1]);
        }
        System.out.println("English and US English differ " + usDifferences + " times");
        System.out.println("chronologies differ " + chronologyDifferences + " times");
    }

    static void show(String label, Supplier<Object> action) {
        String result;
        try {
            result = String.valueOf(action.get());
        } catch (Throwable e) {
            result = e.getClass().getName() + ": " + e.getMessage();
        }
        System.out.println(label + " -> " + result);
    }

    static void formatting() {
        String[] templates = {
            "y", "yM", "yMd", "yMEd", "yMMM", "yMMMd", "yMMMEd", "yMMMM", "yMMMMd", "yMMMMEEEEd", "yQQQ", "yQQQQ",
            "yw", "Gy", "GyMd", "GyMMMd", "GyMMMEd", "yyyyMMMd", "M", "MMM", "Md", "MMMd", "MMMEd", "MMMMd", "E", "d", "Ed",
            "h", "H", "j", "hm", "Hm", "jm", "jms", "hms", "Hms", "ms", "hmv", "Hmv", "jmv", "jmsv", "Ehm", "EHm", "EHms",
            "yMMMdjm", "yMMMEdjms", "yMdHm", "MMMdjmv", "Ejm", "dj", "Gyjm", "yMMMEEEEdjm",
        };
        ZoneId newYork = ZoneId.of("America/New_York");
        TemporalAccessor[] values = {
            ZonedDateTime.of(2020, 6, 16, 15, 4, 5, 0, newYork),
            ZonedDateTime.of(2021, 1, 3, 0, 30, 9, 0, ZoneId.of("Europe/London")),
            OffsetDateTime.of(2019, 12, 31, 23, 59, 59, 0, ZoneOffset.ofHours(5)),
            LocalDateTime.of(1999, 3, 4, 12, 0, 0),
            LocalDate.of(2020, 6, 16),
            LocalTime.of(15, 4, 5),
        };
        for (String template : templates) {
            for (Locale locale : LOCALES) {
                DateTimeFormatter formatter = DateTimeFormatter.ofLocalizedPattern(template).withLocale(locale);
                StringBuilder line = new StringBuilder(template + " '" + locale + "' " + formatter);
                for (TemporalAccessor value : values) {
                    String text;
                    try {
                        text = formatter.format(value);
                    } catch (Exception e) {
                        text = e.getClass().getSimpleName();
                    }
                    line.append(" | ").append(text);
                }
                System.out.println(line);
            }
        }
        ZonedDateTime moment = ZonedDateTime.of(2020, 6, 16, 15, 4, 5, 0, newYork);
        for (Chronology chronology : CHRONOLOGIES) {
            for (String template : new String[] {"yMMMd", "GyMMMEd", "yMd", "jm"}) {
                DateTimeFormatter formatter = DateTimeFormatter.ofLocalizedPattern(template).withLocale(Locale.US)
                        .withChronology(chronology);
                System.out.println(chronology.getId() + " " + template + " " + formatter.format(moment));
            }
        }
        for (String template : new String[] {"yMMMd", "yMMMEd", "yMd", "yMMMM", "Gy"}) {
            for (Locale locale : LOCALES) {
                DateTimeFormatter formatter = DateTimeFormatter.ofLocalizedPattern(template).withLocale(locale);
                String text = formatter.format(LocalDate.of(2020, 6, 16));
                show("parse " + template + " '" + locale + "' " + text, () -> {
                    TemporalAccessor parsed = formatter.parse(text);
                    return "year " + parsed.getLong(ChronoField.YEAR) + " month " + parsed.getLong(ChronoField.MONTH_OF_YEAR)
                            + (parsed.isSupported(ChronoField.DAY_OF_MONTH) ? " day " + parsed.getLong(ChronoField.DAY_OF_MONTH) : "");
                });
            }
        }
        show("parse jm", () -> LocalTime.parse("3:04 PM", DateTimeFormatter.ofLocalizedPattern("jm").withLocale(Locale.US)));
        show("parse jm space", () -> LocalTime.parse("3:04 PM", DateTimeFormatter.ofLocalizedPattern("jm").withLocale(Locale.US)));
        show("parse jm UK", () -> LocalTime.parse("15:04", DateTimeFormatter.ofLocalizedPattern("jm").withLocale(Locale.UK)));
    }

    static void exceptions() {
        Chronology iso = IsoChronology.INSTANCE;
        show("null template", () -> DateTimeFormatterBuilder.getLocalizedDateTimePattern((String) null, iso, Locale.US));
        show("null chronology", () -> DateTimeFormatterBuilder.getLocalizedDateTimePattern("yMd", null, Locale.US));
        show("null locale", () -> DateTimeFormatterBuilder.getLocalizedDateTimePattern("yMd", iso, null));
        show("all null", () -> DateTimeFormatterBuilder.getLocalizedDateTimePattern((String) null, null, null));
        for (Locale locale : LOCALES) {
            show("unresolved '" + locale + "'", () -> DateTimeFormatterBuilder.getLocalizedDateTimePattern("G", iso, locale));
            show("empty '" + locale + "'", () -> DateTimeFormatterBuilder.getLocalizedDateTimePattern("", iso, locale));
            show("invalid '" + locale + "'", () -> DateTimeFormatterBuilder.getLocalizedDateTimePattern("yMdq", iso, locale));
            show("invalid order '" + locale + "'", () -> DateTimeFormatterBuilder.getLocalizedDateTimePattern("MMMMy", iso, locale));
            show("invalid width '" + locale + "'", () -> DateTimeFormatterBuilder.getLocalizedDateTimePattern("EEEEEE", iso, locale));
            show("invalid non-ASCII '" + locale + "'", () -> DateTimeFormatterBuilder.getLocalizedDateTimePattern("yMdé", iso, locale));
        }
        show("ofLocalizedPattern null", () -> DateTimeFormatter.ofLocalizedPattern(null));
        show("ofLocalizedPattern invalid", () -> DateTimeFormatter.ofLocalizedPattern("zz9"));
        show("ofLocalizedPattern empty", () -> DateTimeFormatter.ofLocalizedPattern(""));
        show("ofLocalizedPattern unresolved", () -> DateTimeFormatter.ofLocalizedPattern("G"));
        show("unresolved at format", () -> DateTimeFormatter.ofLocalizedPattern("G").withLocale(Locale.US).format(LocalDate.of(2020, 6, 16)));
        show("unresolved at parse", () -> DateTimeFormatter.ofLocalizedPattern("G").withLocale(Locale.UK).parse("x"));
        show("toString", () -> DateTimeFormatter.ofLocalizedPattern("yMMMd"));
        show("chronology", () -> DateTimeFormatter.ofLocalizedPattern("yMMMd").getChronology());
        show("appendLocalized", () -> new DateTimeFormatterBuilder().appendLocalized("yMMMd").toFormatter(Locale.US)
                .format(LocalDate.of(2020, 6, 16)));
        show("appendLocalized twice", () -> new DateTimeFormatterBuilder().appendLocalized("yMd").appendLiteral(' ')
                .appendLocalized("jm").toFormatter(Locale.UK).format(LocalDateTime.of(2020, 6, 16, 15, 4)));
        show("appendLocalized invalid", () -> new DateTimeFormatterBuilder().appendLocalized("q"));
        show("appendLocalized null", () -> new DateTimeFormatterBuilder().appendLocalized((String) null));
        show("appendLocalized toString", () -> new DateTimeFormatterBuilder().appendLocalized("yMMMd").toFormatter(Locale.US));
        show("missing fields", () -> DateTimeFormatter.ofLocalizedPattern("yMMMd").withLocale(Locale.US).format(LocalTime.of(1, 2)));
        show("no zone", () -> DateTimeFormatter.ofLocalizedPattern("jmv").withLocale(Locale.US).format(LocalTime.of(15, 4)));
    }

    public static void main(String[] args) {
        String stepText = System.getenv("TEMPLATE_STEP");
        int step = stepText == null ? 1 : Integer.parseInt(stepText);
        System.out.println("== the pattern of each template");
        sweep(step);
        System.out.println("== formatting and parsing");
        formatting();
        System.out.println("== exceptions");
        exceptions();
    }
}
