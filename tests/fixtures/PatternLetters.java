import java.text.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.TemporalQueries;
import java.util.*;

/** Every count of the `B` and `v` letters, what the accepted ones print and parse, and month names that are null. */
public class PatternLetters {
    static void show(String what, java.util.function.Supplier<Object> body) {
        try {
            System.out.println(what + ": " + body.get());
        } catch (RuntimeException e) {
            System.out.println(what + ": " + e);
        }
    }

    public static void main(String[] args) {
        for (String letter : new String[] {"B", "v"}) {
            for (int count = 1; count <= 7; count++) {
                String pattern = letter.repeat(count);
                show(pattern, () -> DateTimeFormatter.ofPattern(pattern, Locale.US));
                show("H" + pattern + "'x'", () -> DateTimeFormatter.ofPattern("H" + pattern + "'x'", Locale.US));
            }
        }
        ZonedDateTime[] times = {
            ZonedDateTime.of(2026, 7, 4, 0, 0, 0, 0, ZoneId.of("America/New_York")),
            ZonedDateTime.of(2026, 1, 4, 12, 0, 0, 0, ZoneId.of("Europe/London")),
            ZonedDateTime.of(2026, 7, 4, 21, 30, 0, 0, ZoneId.of("Asia/Tokyo")),
        };
        // the accepted widths, the offset letters beside them, then padding and optional sections
        for (String pattern : new String[] {"B", "BBBB", "BBBBB", "v", "vvvv", "O", "OOOO", "ZZZZ",
                "ppppppppppppppppppppppB|", "ppppppppppppppppppppppv|", "[B]", "[ v]"}) {
            // every letter has data for US English; day periods and printed zone names for all three
            boolean offset = pattern.startsWith("O") || pattern.startsWith("Z");
            boolean zoneName = pattern.contains("v");
            Locale[] locales = offset ? new Locale[] {Locale.ROOT, Locale.US}
                    : new Locale[] {Locale.ROOT, Locale.US, Locale.UK};
            for (Locale locale : locales) {
                for (ZonedDateTime time : times) {
                    show(pattern + " " + locale + " " + time.getZone(), () -> {
                        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm " + pattern, locale);
                        String text = formatter.format(time);
                        if (zoneName && !locale.equals(Locale.US)) {
                            return formatter + " | " + text;
                        }
                        TemporalAccessor parsed = formatter.parse(text);
                        return formatter + " | " + text + " | " + LocalDateTime.from(parsed) + " "
                                + parsed.query(TemporalQueries.zone());
                    });
                }
            }
        }
        for (String pattern : new String[] {"B", "BBBB", "BBBBB", "v", "vvvv"}) {
            show("date only " + pattern, () -> DateTimeFormatter.ofPattern(pattern, Locale.US).format(LocalDate.EPOCH));
            show("optional date only " + pattern,
                    () -> "<" + DateTimeFormatter.ofPattern("[" + pattern + "]", Locale.US).format(LocalDate.EPOCH) + ">");
            show("builder " + pattern, () -> new DateTimeFormatterBuilder().appendPattern(pattern).toFormatter(Locale.US));
        }
        // localized templates whose patterns hold these letters
        for (String template : new String[] {"Bh", "Bhm", "Bhms", "EBhm", "Hmv", "hmv", "Hmvvvv"}) {
            for (Locale locale : new Locale[] {Locale.US, Locale.UK}) {
                show("template " + template + " " + locale, () ->
                        DateTimeFormatter.ofLocalizedPattern(template).withLocale(locale).format(times[0]));
            }
        }
        for (String pattern : new String[] {"MMM", "MMMM", "MMMMM", "M"}) {
            for (int hole : new int[] {0, 11}) {
                show(pattern + " " + hole, () -> {
                    DateFormatSymbols symbols = new DateFormatSymbols(Locale.US);
                    String[] months = symbols.getMonths();
                    String[] shorts = symbols.getShortMonths();
                    months[hole] = null;
                    shorts[hole] = null;
                    symbols.setMonths(months);
                    symbols.setShortMonths(shorts);
                    SimpleDateFormat format = new SimpleDateFormat(pattern + " d", symbols);
                    return format.format(new GregorianCalendar(2024, hole, 7).getTime());
                });
            }
        }
    }
}
