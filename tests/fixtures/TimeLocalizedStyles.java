import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.chrono.AbstractChronology;
import java.time.chrono.ChronoLocalDate;
import java.time.chrono.Chronology;
import java.time.chrono.Era;
import java.time.chrono.IsoChronology;
import java.time.chrono.JapaneseChronology;
import java.time.chrono.MinguoChronology;
import java.time.chrono.ThaiBuddhistChronology;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.FormatStyle;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoField;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.TemporalField;
import java.time.temporal.ValueRange;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

// The FormatStyle formats of java.time in the root locale, English, US English and British English:
// every pattern, printing and parsing, each chronology, and the exceptions for bad arguments.
public class TimeLocalizedStyles {
    /** A chronology that only reports a calendar type, which is what picks its patterns. */
    static final class Typed extends AbstractChronology {
        private final String type;

        Typed(String type) { this.type = type; }

        public String getId() { return "Typed-" + type; }
        public String getCalendarType() { return type; }
        public ChronoLocalDate date(int year, int month, int day) { throw new UnsupportedOperationException(); }
        public ChronoLocalDate dateYearDay(int year, int day) { throw new UnsupportedOperationException(); }
        public ChronoLocalDate dateEpochDay(long day) { throw new UnsupportedOperationException(); }
        public ChronoLocalDate date(TemporalAccessor temporal) { throw new UnsupportedOperationException(); }
        public boolean isLeapYear(long year) { return false; }
        public int prolepticYear(Era era, int year) { return year; }
        public Era eraOf(int value) { throw new UnsupportedOperationException(); }
        public List<Era> eras() { return List.of(); }
        public ValueRange range(ChronoField field) { return field.range(); }
        public ChronoLocalDate resolveDate(Map<TemporalField, Long> values, ResolverStyle style) { return null; }
    }

    /** Prints text with its non-ASCII characters escaped, so a narrow no-break space shows. */
    static String escape(String text) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= ' ' && c <= '~') {
                out.append(c);
            } else {
                out.append("<").append(Integer.toHexString(c)).append(">");
            }
        }
        return out.toString();
    }

    static void show(String label, Supplier<Object> step) {
        try {
            System.out.println(label + ": " + escape(String.valueOf(step.get())));
        } catch (RuntimeException e) {
            System.out.println(label + ": threw " + e.getClass().getName() + ": " + escape(String.valueOf(e.getMessage())));
        }
    }

    static String pattern(FormatStyle date, FormatStyle time, Chronology chrono, Locale locale) {
        return DateTimeFormatterBuilder.getLocalizedDateTimePattern(date, time, chrono, locale);
    }

    public static void main(String[] args) {
        Locale[] locales = {Locale.ROOT, Locale.ENGLISH, Locale.US, Locale.UK};
        FormatStyle[] styles = FormatStyle.values();
        patterns(locales, styles);
        printing(locales, styles);
        parsing(locales, styles);
        temporals(styles);
        chronologies(locales, styles);
        overrides();
        arguments();
    }

    /** A message about a value under an overriding chronology or zone names both. */
    static void overrides() {
        LocalTime time = LocalTime.of(0, 5, 9);
        LocalDateTime local = LocalDateTime.of(2024, 2, 29, 0, 5, 9);
        ZoneOffset offset = ZoneOffset.ofHours(2);
        DateTimeFormatter id = DateTimeFormatter.ofPattern("VV");
        show("iso over time", () -> id.withChronology(IsoChronology.INSTANCE).format(time));
        show("iso over date-time", () -> id.withChronology(IsoChronology.INSTANCE).format(local));
        show("thai over date-time", () -> id.withChronology(ThaiBuddhistChronology.INSTANCE).format(local));
        show("iso over thai date", () -> id.withChronology(IsoChronology.INSTANCE)
                .format(ThaiBuddhistChronology.INSTANCE.date(local.toLocalDate())));
        // A region-only zone ID refuses an offset, so these fail with the zone applied. The query's
        // own text differs between runs and is cut off.
        DateTimeFormatter region = new DateTimeFormatterBuilder().appendZoneRegionId().toFormatter().withZone(offset);
        TemporalAccessor[] values = {time, local};
        for (TemporalAccessor value : values) {
            show("zone over " + value, () -> fromTemporal(() -> region.format(value)));
            show("zone and thai over " + value,
                    () -> fromTemporal(() -> region.withChronology(ThaiBuddhistChronology.INSTANCE).format(value)));
        }
    }

    static String fromTemporal(Supplier<String> step) {
        try {
            return step.get();
        } catch (DateTimeException e) {
            return e.getMessage().substring(e.getMessage().indexOf(" from temporal "));
        }
    }

    static void patterns(Locale[] locales, FormatStyle[] styles) {
        for (Locale locale : locales) {
            for (FormatStyle style : styles) {
                show(locale + " date " + style, () -> pattern(style, null, IsoChronology.INSTANCE, locale));
                show(locale + " time " + style, () -> pattern(null, style, IsoChronology.INSTANCE, locale));
                for (FormatStyle time : styles) {
                    show(locale + " " + style + " " + time, () -> pattern(style, time, IsoChronology.INSTANCE, locale));
                }
            }
        }
    }

    static void printing(Locale[] locales, FormatStyle[] styles) {
        LocalDate[] dates = {LocalDate.of(2024, 2, 29), LocalDate.of(2024, 9, 5), LocalDate.of(1, 1, 1),
            LocalDate.of(-5, 12, 31), LocalDate.of(12345, 6, 7), LocalDate.of(1899, 6, 7)};
        LocalTime[] times = {LocalTime.MIDNIGHT, LocalTime.of(0, 5, 9), LocalTime.NOON, LocalTime.of(23, 59, 59, 999)};
        for (Locale locale : locales) {
            for (FormatStyle style : styles) {
                DateTimeFormatter date = DateTimeFormatter.ofLocalizedDate(style).withLocale(locale);
                for (LocalDate value : dates) {
                    show(locale + " " + style + " " + value, () -> date.format(value));
                }
            }
            for (FormatStyle style : new FormatStyle[] {FormatStyle.MEDIUM, FormatStyle.SHORT}) {
                DateTimeFormatter time = DateTimeFormatter.ofLocalizedTime(style).withLocale(locale);
                for (LocalTime value : times) {
                    show(locale + " " + style + " " + value, () -> time.format(value));
                }
                DateTimeFormatter both = DateTimeFormatter.ofLocalizedDateTime(style).withLocale(locale);
                show(locale + " " + style + " both", () -> both.format(LocalDateTime.of(2024, 9, 5, 15, 4, 7)));
                for (FormatStyle dateStyle : styles) {
                    DateTimeFormatter mixed = DateTimeFormatter.ofLocalizedDateTime(dateStyle, style).withLocale(locale);
                    show(locale + " " + dateStyle + "+" + style, () -> mixed.format(LocalDateTime.of(2024, 9, 5, 15, 4, 7)));
                }
            }
        }
        // Without withLocale the default locale applies.
        show("default locale", () -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(LocalDate.of(2024, 2, 29)));
        // One formatter, switched between locales after use.
        DateTimeFormatter shared = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT);
        for (int round = 0; round < 2; round++) {
            for (Locale locale : locales) {
                show("shared " + locale, () -> shared.withLocale(locale).format(LocalDate.of(2024, 9, 5)));
            }
        }
        DateTimeFormatter composed = new DateTimeFormatterBuilder()
                .appendLiteral('[')
                .appendLocalized(FormatStyle.LONG, null)
                .appendLiteral(" | ")
                .appendLocalized(null, FormatStyle.SHORT)
                .appendLiteral(']')
                .toFormatter(Locale.UK);
        show("composed", () -> composed.format(LocalDateTime.of(2024, 9, 5, 15, 4)));
        show("composed parse", () -> LocalDateTime.parse("[5 September 2024 | 15:04]", composed));
    }

    static void parsing(Locale[] locales, FormatStyle[] styles) {
        for (Locale locale : locales) {
            for (FormatStyle style : styles) {
                DateTimeFormatter date = DateTimeFormatter.ofLocalizedDate(style).withLocale(locale);
                LocalDate value = LocalDate.of(2024, 9, 5);
                show(locale + " " + style + " parse date", () -> LocalDate.parse(date.format(value), date));
            }
            for (FormatStyle style : new FormatStyle[] {FormatStyle.MEDIUM, FormatStyle.SHORT}) {
                DateTimeFormatter both = DateTimeFormatter.ofLocalizedDateTime(style).withLocale(locale);
                LocalDateTime value = LocalDateTime.of(2024, 9, 5, 15, 4, 7);
                show(locale + " " + style + " parse both", () -> LocalDateTime.parse(both.format(value), both));
            }
        }
        DateTimeFormatter time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.US);
        show("parse narrow space", () -> LocalTime.parse("3:04 PM", time));
        show("parse plain space", () -> LocalTime.parse("3:04 PM", time));
        show("parse lower case", () -> LocalTime.parse("3:04 pm", time));
        DateTimeFormatter medium = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM);
        show("parse day past month end", () -> LocalDate.parse("Feb 30, 2023", medium));
        show("parse junk", () -> LocalDate.parse("nope", medium));
    }

    static void temporals(FormatStyle[] styles) {
        LocalDateTime local = LocalDateTime.of(2024, 2, 29, 0, 5, 9);
        // Zones that print an offset or an ID; the names of region zones need data this build lacks.
        TemporalAccessor[] values = {
            local,
            ZonedDateTime.of(local, ZoneOffset.UTC),
            ZonedDateTime.of(local, ZoneOffset.ofHoursMinutes(5, 30)),
            ZonedDateTime.of(local, ZoneId.of("GMT+02:00")),
            OffsetDateTime.of(local, ZoneOffset.ofHours(-3)),
            local.toLocalDate(),
            local.toLocalTime(),
            Instant.EPOCH,
        };
        for (FormatStyle style : styles) {
            for (TemporalAccessor value : values) {
                show(style + " date of " + value, () -> DateTimeFormatter.ofLocalizedDate(style).format(value));
                show(style + " time of " + value, () -> DateTimeFormatter.ofLocalizedTime(style).format(value));
                show(style + " both of " + value, () -> DateTimeFormatter.ofLocalizedDateTime(style).format(value));
            }
            show(style + " instant with zone",
                    () -> DateTimeFormatter.ofLocalizedDateTime(style).withZone(ZoneOffset.UTC).format(Instant.EPOCH));
        }
    }

    static void chronologies(Locale[] locales, FormatStyle[] styles) {
        Chronology[] builtIn = {ThaiBuddhistChronology.INSTANCE, JapaneseChronology.INSTANCE,
            MinguoChronology.INSTANCE};
        for (Chronology chrono : builtIn) {
            for (Locale locale : locales) {
                for (FormatStyle style : styles) {
                    String label = chrono.getId() + " " + locale + " " + style;
                    show(label + " pattern", () -> pattern(style, style, chrono, locale));
                    show(label + " time pattern", () -> pattern(null, style, chrono, locale));
                    DateTimeFormatter date = DateTimeFormatter.ofLocalizedDate(style)
                            .withChronology(chrono).withLocale(locale);
                    show(label, () -> date.format(LocalDate.of(2024, 2, 29)));
                    show(label + " parse", () -> LocalDate.from(date.parse(date.format(LocalDate.of(2024, 2, 29)))));
                }
            }
        }
        String[] types = {"iso8601", "gregory", "japanese", "buddhist", "roc", "generic", "islamic",
            "islamic-umalqura", "islamic-tbla", "islamicfoo", "xislamic", "Islamic", "JAPANESE", "japanese-x",
            "coptic", "persian", ""};
        for (String type : types) {
            show("type '" + type + "'", () -> pattern(FormatStyle.SHORT, FormatStyle.SHORT, new Typed(type), Locale.US));
        }
    }

    static void arguments() {
        show("both null", () -> pattern(null, null, IsoChronology.INSTANCE, Locale.US));
        show("null chronology", () -> pattern(FormatStyle.SHORT, null, null, Locale.US));
        show("null locale", () -> pattern(FormatStyle.SHORT, null, IsoChronology.INSTANCE, null));
        show("builder both null", () -> new DateTimeFormatterBuilder().appendLocalized((FormatStyle) null, null));
        show("date null", () -> DateTimeFormatter.ofLocalizedDate(null));
        show("time null", () -> DateTimeFormatter.ofLocalizedTime(null));
        show("date-time null", () -> DateTimeFormatter.ofLocalizedDateTime(null));
        show("date formatter", () -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM));
        show("time formatter", () -> DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT));
        show("date-time formatter", () -> DateTimeFormatter.ofLocalizedDateTime(FormatStyle.LONG, FormatStyle.FULL));
        show("chronology", () -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).getChronology());
    }
}
