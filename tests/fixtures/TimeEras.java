import java.text.ParsePosition;
import java.time.LocalDate;
import java.time.chrono.ChronoLocalDate;
import java.time.chrono.Chronology;
import java.time.chrono.Era;
import java.time.chrono.IsoChronology;
import java.time.chrono.JapaneseChronology;
import java.time.chrono.JapaneseDate;
import java.time.chrono.MinguoChronology;
import java.time.chrono.ThaiBuddhistChronology;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.ResolverStyle;
import java.time.format.TextStyle;
import java.time.temporal.ChronoField;
import java.time.temporal.TemporalAccessor;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

// Era names in every chronology, style and probed locale: through Era.getDisplayName, through a
// formatter printing a date of that era, and parsed back strictly, leniently and ignoring case.
public class TimeEras {
    static final Locale[] LOCALES = {Locale.ROOT, Locale.ENGLISH, Locale.US, Locale.UK};

    static void show(String label, Supplier<Object> step) {
        try {
            System.out.println(label + ": " + step.get());
        } catch (RuntimeException e) {
            System.out.println(label + ": threw " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    // A failed resolve prints only the exception's class: its message embeds the parse state's
    // toString, which differs from the JVM's for every chronology.
    static void showResolved(String label, Supplier<Object> step) {
        try {
            System.out.println(label + ": " + step.get());
        } catch (RuntimeException e) {
            String message = e.getMessage();
            System.out.println(label + ": threw " + e.getClass().getName()
                    + (message.contains("Unable to obtain") ? "" : ": " + message));
        }
    }

    static String parseEra(String text, TextStyle style, Chronology chrono, Locale locale, String mode) {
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

    // One date per era, and the era list.
    static void chronology(Chronology chrono, List<Era> eras, LocalDate... samples) {
        for (Locale locale : LOCALES) {
            for (int i = 0; i < eras.size(); i++) {
                Era era = eras.get(i);
                ChronoLocalDate date = chrono.date(samples[i]);
                String label = "[" + locale + "] " + chrono.getId() + " " + era.getValue();
                for (TextStyle style : TextStyle.values()) {
                    show(label + " " + style + " name", () -> era.getDisplayName(style, locale));
                    show(label + " " + style + " print", () -> new DateTimeFormatterBuilder().appendText(ChronoField.ERA, style)
                            .toFormatter(locale).format(date));
                    show(label + " " + style + " parse", () -> {
                        String text = era.getDisplayName(style, locale);
                        return parseEra(text, style, chrono, locale, "strict") + " " + parseEra(text, style, chrono, locale, "lenient")
                                + " " + parseEra(text.toUpperCase(Locale.ROOT), style, chrono, locale, "insensitive");
                    });
                }
                show(label + " pattern", () -> DateTimeFormatter.ofPattern("G GGGG GGGGG y", locale).format(date));
            }
        }
    }

    public static void main(String[] args) {
        chronology(IsoChronology.INSTANCE, IsoChronology.INSTANCE.eras(), LocalDate.of(-10, 1, 1), LocalDate.of(2020, 3, 4));
        chronology(JapaneseChronology.INSTANCE, JapaneseChronology.INSTANCE.eras(), LocalDate.of(1873, 1, 1), LocalDate.of(1920, 1, 1),
                LocalDate.of(1950, 1, 1), LocalDate.of(2000, 1, 1), LocalDate.of(2020, 3, 4));
        chronology(ThaiBuddhistChronology.INSTANCE, ThaiBuddhistChronology.INSTANCE.eras(), LocalDate.of(-600, 1, 1), LocalDate.of(2020, 3, 4));
        chronology(MinguoChronology.INSTANCE, MinguoChronology.INSTANCE.eras(), LocalDate.of(1900, 1, 1), LocalDate.of(2020, 3, 4));

        LocalDate iso = LocalDate.of(2020, 3, 4);
        DateTimeFormatter japanese = DateTimeFormatter.ofPattern("G y-MM-dd", Locale.US).withChronology(JapaneseChronology.INSTANCE);
        show("override chronology print", () -> japanese.format(iso));
        show("override chronology parse", () -> JapaneseDate.from(japanese.parse("Reiwa 2-03-04")));
        show("override chronology parse Showa", () -> JapaneseDate.from(japanese.parse("Shōwa 64-01-07")));
        show("override chronology parse ISO name", () -> japanese.parse("AD 2-03-04"));
        show("ISO parse Japanese name", () -> DateTimeFormatter.ofPattern("G y-MM-dd", Locale.US).parse("Reiwa 2-03-04"));
        show("minguo parse", () -> MinguoChronology.INSTANCE.date(DateTimeFormatter.ofPattern("G y-MM-dd", Locale.US)
                .withChronology(MinguoChronology.INSTANCE).parse("Minguo 109-03-04")));
        show("thai parse", () -> ThaiBuddhistChronology.INSTANCE.date(DateTimeFormatter.ofPattern("GGGG y-MM-dd", Locale.UK)
                .withChronology(ThaiBuddhistChronology.INSTANCE).parse("BE 2563-03-04")));
        show("chronology from text", () -> new DateTimeFormatterBuilder().appendChronologyId().appendLiteral(' ')
                .appendText(ChronoField.ERA, TextStyle.SHORT).toFormatter(Locale.US).parseUnresolved("Minguo Minguo", new ParsePosition(0))
                .getLong(ChronoField.ERA));
        for (ResolverStyle style : ResolverStyle.values()) {
            showResolved("minguo numeric " + style, () -> MinguoChronology.INSTANCE.date(DateTimeFormatter.ofPattern("y-MM-dd")
                    .withChronology(MinguoChronology.INSTANCE).withResolverStyle(style).parse("109-03-04")));
            showResolved("minguo era numeric " + style, () -> MinguoChronology.INSTANCE.date(DateTimeFormatter.ofPattern("G y-MM-dd", Locale.US)
                    .withChronology(MinguoChronology.INSTANCE).withResolverStyle(style).parse("B.R.O.C. 12-02-30")));
            showResolved("japanese year of era without era " + style, () -> JapaneseDate.from(DateTimeFormatter.ofPattern("yyyy-MM-dd")
                    .withChronology(JapaneseChronology.INSTANCE).withResolverStyle(style).parse("2020-03-04")));
            showResolved("japanese era " + style, () -> JapaneseDate.from(DateTimeFormatter.ofPattern("G y-MM-dd", Locale.US)
                    .withChronology(JapaneseChronology.INSTANCE).withResolverStyle(style).parse("Heisei 31-05-01")));
            showResolved("thai proleptic " + style, () -> ThaiBuddhistChronology.INSTANCE.date(DateTimeFormatter.ofPattern("uuuu-MM-dd")
                    .withChronology(ThaiBuddhistChronology.INSTANCE).withResolverStyle(style).parse("2563-02-30")));
        }
        show("japanese narrow lenient", () -> parseEra("R", TextStyle.NARROW, JapaneseChronology.INSTANCE, Locale.US, "lenient"));
        show("iso narrow lenient", () -> parseEra("A", TextStyle.NARROW, IsoChronology.INSTANCE, Locale.US, "lenient"));
    }
}
