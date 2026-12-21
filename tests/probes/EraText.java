import java.text.ParsePosition;
import java.time.LocalDate;
import java.time.chrono.ChronoLocalDate;
import java.time.chrono.Chronology;
import java.time.chrono.Era;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.TextStyle;
import java.time.temporal.ChronoField;
import java.time.temporal.TemporalAccessor;
import java.util.List;
import java.util.Locale;

// Prints each built-in chronology's era names in every style, in the root locale and three English
// ones: through Era.getDisplayName and through a formatter printing a date in that era. Then it
// parses each name back, strictly in its own style, leniently, and case-insensitively. classlib's
// era names in SimpleDateTimeTextProvider come from this output on OpenJDK 25.
//
// Run: java tests/probes/EraText.java
public class EraText {
    static final String[] CHRONOLOGIES = {"ISO", "Japanese", "ThaiBuddhist", "Minguo", "Hijrah-umalqura"};

    // One ISO date inside each era, in the order of Chronology.eras().
    static LocalDate[] samples(String id) {
        switch (id) {
            case "ISO": return new LocalDate[] {LocalDate.of(-10, 1, 1), LocalDate.of(2020, 3, 4)};
            case "Japanese": return new LocalDate[] {LocalDate.of(1873, 1, 1), LocalDate.of(1920, 1, 1), LocalDate.of(1950, 1, 1),
                LocalDate.of(2000, 1, 1), LocalDate.of(2020, 3, 4)};
            case "ThaiBuddhist": return new LocalDate[] {LocalDate.of(-600, 1, 1), LocalDate.of(2020, 3, 4)};
            case "Minguo": return new LocalDate[] {LocalDate.of(1900, 1, 1), LocalDate.of(2020, 3, 4)};
            default: return new LocalDate[] {LocalDate.of(2020, 3, 4)};
        }
    }

    static String parse(String text, TextStyle style, Chronology chrono, Locale locale, String mode) {
        DateTimeFormatterBuilder b = new DateTimeFormatterBuilder();
        if (mode.equals("insensitive")) {
            b.parseCaseInsensitive();
        }
        if (mode.equals("lenient")) {
            b.parseLenient();
        }
        DateTimeFormatter f = b.appendText(ChronoField.ERA, style).toFormatter(locale).withChronology(chrono);
        ParsePosition pos = new ParsePosition(0);
        TemporalAccessor parsed = f.parseUnresolved(text, pos);
        if (parsed == null) {
            return "fail@" + pos.getErrorIndex();
        }
        return parsed.getLong(ChronoField.ERA) + (pos.getIndex() == text.length() ? "" : "+" + text.substring(pos.getIndex()));
    }

    public static void main(String[] args) {
        for (Locale locale : new Locale[] {Locale.ROOT, Locale.ENGLISH, Locale.US, Locale.UK}) {
            for (String id : CHRONOLOGIES) {
                Chronology chrono = Chronology.of(id);
                List<Era> eras = chrono.eras();
                LocalDate[] samples = samples(id);
                if (samples.length != eras.size()) {
                    throw new AssertionError(id + " has " + eras.size() + " eras: " + eras);
                }
                for (int i = 0; i < eras.size(); i++) {
                    Era era = eras.get(i);
                    ChronoLocalDate date = chrono.date(samples[i]);
                    StringBuilder names = new StringBuilder();
                    StringBuilder printed = new StringBuilder();
                    for (TextStyle style : TextStyle.values()) {
                        String sep = names.length() == 0 ? "" : " | ";
                        names.append(sep).append(era.getDisplayName(style, locale));
                        printed.append(printed.length() == 0 ? "" : " | ")
                                .append(new DateTimeFormatterBuilder().appendText(ChronoField.ERA, style).toFormatter(locale).format(date));
                    }
                    System.out.println("[" + locale + "] " + id + " " + era + " (" + era.getValue() + ") name: " + names);
                    System.out.println("[" + locale + "] " + id + " " + era + " (" + era.getValue() + ") print: " + printed);
                    for (TextStyle style : TextStyle.values()) {
                        String text = era.getDisplayName(style, locale);
                        System.out.println("[" + locale + "] " + id + " " + era + " parse " + style + " '" + text + "': strict "
                                + parse(text, style, chrono, locale, "strict") + ", lenient " + parse(text, style, chrono, locale, "lenient")
                                + ", upper " + parse(text.toUpperCase(Locale.ROOT), style, chrono, locale, "insensitive"));
                    }
                }
            }
        }
    }
}
