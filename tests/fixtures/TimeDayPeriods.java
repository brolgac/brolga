import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.chrono.ThaiBuddhistChronology;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.ResolverStyle;
import java.time.format.TextStyle;
import java.util.Locale;
import java.util.function.Supplier;

public class TimeDayPeriods {
    static void show(String label, Supplier<Object> step) {
        try {
            System.out.println(label + ": " + step.get());
        } catch (RuntimeException e) {
            String message = e.getMessage();
            boolean helpful = e instanceof NullPointerException && (message == null || message.startsWith("Cannot invoke"));
            System.out.println(label + ": threw " + e.getClass().getName() + (helpful ? "" : ": " + message));
        }
    }

    static final Locale[] LOCALES = {Locale.ROOT, Locale.ENGLISH, Locale.US, Locale.UK};
    static final ResolverStyle[] STYLES = {ResolverStyle.STRICT, ResolverStyle.SMART, ResolverStyle.LENIENT};

    static DateTimeFormatter f(String pattern, Locale locale, ResolverStyle style) {
        return DateTimeFormatter.ofPattern(pattern, locale).withResolverStyle(style);
    }

    public static void main(String[] args) {
        for (String letters : new String[] {"B", "BB", "BBB", "BBBB", "BBBBB", "BBBBBB"}) {
            show("pattern " + letters, () -> DateTimeFormatter.ofPattern(letters, Locale.US).toString());
        }
        show("null style", () -> new DateTimeFormatterBuilder().appendDayPeriodText(null));
        show("toString", () -> new DateTimeFormatterBuilder().appendDayPeriodText(TextStyle.FULL_STANDALONE).toFormatter(Locale.US));

        // Every minute of the day in each locale and width.
        for (Locale locale : LOCALES) {
            for (String pattern : new String[] {"B", "BBBB", "BBBBB"}) {
                DateTimeFormatter formatter = DateTimeFormatter.ofPattern(pattern, locale);
                StringBuilder runs = new StringBuilder();
                String last = null;
                for (int minute = 0; minute < 1440; minute++) {
                    String text = formatter.format(LocalTime.of(minute / 60, minute % 60, minute % 7, minute));
                    if (!text.equals(last)) {
                        runs.append(minute).append('=').append(text).append("; ");
                        last = text;
                    }
                }
                System.out.println(locale + " " + pattern + " " + runs);
            }
        }
        show("date only", () -> DateTimeFormatter.ofPattern("B", Locale.US).format(java.time.LocalDate.of(2024, 1, 1)));
        show("optional date only", () -> DateTimeFormatter.ofPattern("[B]", Locale.US).format(java.time.LocalDate.of(2024, 1, 1)));
        show("zoned", () -> DateTimeFormatter.ofPattern("h:mm B", Locale.US).format(ZonedDateTime.of(2024, 3, 5, 15, 4, 0, 0, ZoneId.of("UTC"))));
        for (Locale locale : LOCALES) {
            show(locale + " localized Bhm", () -> DateTimeFormatter.ofLocalizedPattern("Bhm").withLocale(locale).format(LocalTime.of(15, 4)));
            show(locale + " localized Bh", () -> DateTimeFormatter.ofLocalizedPattern("Bh").withLocale(locale).format(LocalTime.of(0, 0)));
        }

        // Parsing: every period name with and without clock fields, in each resolver style.
        String[] times = {"", "5", "5:30", "12:00", "12:30", "0:30", "11:59", "6:00", "9:00", "13:30"};
        String[] names = {"", "midnight", "noon", "mi", "n", "in the morning", "in the afternoon", "in the evening", "at night",
                "AM", "PM", "am", "pm", "a", "p", "IN THE AFTERNOON"};
        for (Locale locale : LOCALES) {
            for (ResolverStyle style : STYLES) {
                for (String pattern : new String[] {"h:mm B", "B", "H:mm B", "K:mm B", "h:mm a B", "a B", "mm B"}) {
                    DateTimeFormatter formatter = f(pattern, locale, style);
                    for (String time : times) {
                        for (String name : names) {
                            String text = (pattern.startsWith("B") || pattern.startsWith("a") ? name + " " + time : time + " " + name).trim();
                            if (pattern.equals("h:mm a B")) {
                                text = time + " PM " + name;
                            } else if (pattern.equals("a B")) {
                                text = "PM " + name;
                            } else if (pattern.equals("mm B")) {
                                text = "30 " + name;
                            } else if (pattern.equals("B")) {
                                text = name;
                            }
                            String input = text;
                            show(locale + " " + style + " [" + pattern + "] '" + input + "'", () -> formatter.parse(input));
                            if (pattern.equals("h:mm B") && !time.isEmpty()) {
                                show("  as time", () -> LocalTime.parse(input, formatter));
                            }
                        }
                    }
                }
            }
        }
        for (ResolverStyle style : STYLES) {
            show(style + " a alone", () -> f("a", Locale.US, style).parse("PM"));
            show(style + " a alone am", () -> f("a", Locale.US, style).parse("AM"));
            show(style + " a mm", () -> {
                java.time.temporal.TemporalAccessor parsed = f("a mm", Locale.US, style).parse("PM 30");
                return parsed.getLong(java.time.temporal.ChronoField.AMPM_OF_DAY) + " " + parsed.getLong(java.time.temporal.ChronoField.MINUTE_OF_HOUR)
                        + " " + parsed.isSupported(java.time.temporal.ChronoField.HOUR_OF_DAY);
            });
            if (style != ResolverStyle.STRICT) {
                show(style + " a date", () -> f("y-M-d a", Locale.US, style).parse("2024-1-1 PM"));
                show(style + " date and time", () -> java.time.LocalDateTime.parse("2024-1-1 7:30 in the morning", f("y-M-d h:mm B", Locale.US, style)));
                show(style + " date and period", () -> java.time.LocalDateTime.parse("2024-1-1 in the afternoon", f("y-M-d B", Locale.US, style)));
            }
            show(style + " B with H and h", () -> f("H h B", Locale.US, style).parse("15 3 in the afternoon"));
            show(style + " B with H and h conflict", () -> f("H h B", Locale.US, style).parse("15 4 in the morning"));
            show(style + " k midnight", () -> f("kk B", Locale.US, style).parse("24 midnight"));
            show(style + " k night", () -> f("kk B", Locale.US, style).parse("24 at night"));
            show(style + " seconds", () -> f("h:mm:ss B", Locale.US, style).parse("12:00:30 noon"));
            show(style + " seconds midnight", () -> f("h:mm:ss B", Locale.US, style).parse("12:00:30 midnight"));
            show(style + " fractions", () -> LocalTime.parse("05:30:15.123 in the afternoon", f("hh:mm:ss.SSS B", Locale.US, style)));
            show(style + " two periods", () -> f("B B", Locale.US, style).parse("noon midnight"));
        }

        // Lenient text parsing reads names of other widths.
        for (TextStyle style : TextStyle.values()) {
            for (String name : new String[] {"mi", "midnight", "noon", "n", "AM", "a", "in the evening"}) {
                show("lenient " + style + " '" + name + "'", () -> new DateTimeFormatterBuilder().parseLenient()
                        .appendDayPeriodText(style).toFormatter(Locale.US).parse(name));
                show("strict " + style + " '" + name + "'", () -> new DateTimeFormatterBuilder()
                        .appendDayPeriodText(style).toFormatter(Locale.US).parse(name));
                show("insensitive " + style + " '" + name.toUpperCase(Locale.ROOT) + "'", () -> new DateTimeFormatterBuilder().parseCaseInsensitive()
                        .appendDayPeriodText(style).toFormatter(Locale.US).parse(name.toUpperCase(Locale.ROOT)));
            }
        }
        show("parse end", () -> DateTimeFormatter.ofPattern("B", Locale.US).parse("noon!"));
        show("parse prefix", () -> DateTimeFormatter.ofPattern("B", Locale.US).parse("in the"));
    }
}
