import java.time.LocalDate;
import java.time.Month;
import java.time.ZoneId;
import java.time.chrono.IsoChronology;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.FormatStyle;
import java.time.format.TextStyle;
import java.util.Locale;
import java.util.function.Supplier;

// The java.time calls this build refuses because it lacks their data. The JDK answers each of
// them, so this is no parity fixture: differential/time.rs pins the messages, and the work that brings
// the data deletes the test and this file.
public class TimeGaps {
    static void show(String label, Supplier<Object> step) {
        try {
            System.out.println(label + ": " + step.get());
        } catch (RuntimeException e) {
            System.out.println(label + ": threw " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        show("ofLocalizedDate fr", () -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
                .withLocale(Locale.FRANCE).format(LocalDate.of(2024, 2, 29)));
        show("localized pattern en_CA", () -> DateTimeFormatterBuilder.getLocalizedDateTimePattern(
                FormatStyle.SHORT, null, IsoChronology.INSTANCE, Locale.CANADA));
        show("text fr", () -> DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.FRANCE).format(LocalDate.of(2024, 2, 29)));
        show("text en_CA", () -> Month.MAY.getDisplayName(TextStyle.FULL, Locale.CANADA));
        show("day period fr", () -> DateTimeFormatter.ofPattern("h:mm B", Locale.FRANCE).format(java.time.LocalTime.of(15, 4)));
        show("day period text en_CA", () -> new DateTimeFormatterBuilder().appendDayPeriodText(TextStyle.NARROW)
                .toFormatter(Locale.CANADA).parse("in the evening"));
        show("zone name fr", () -> ZoneId.of("Europe/Paris").getDisplayName(TextStyle.FULL, Locale.FRANCE));
        show("chronology name fr", () -> java.time.chrono.JapaneseChronology.INSTANCE.getDisplayName(TextStyle.FULL, Locale.FRANCE));
        java.time.chrono.JapaneseDate pastRule = java.time.chrono.JapaneseDate.from(LocalDate.of(292278994, 1, 1));
        show("japanese length past rule", pastRule::lengthOfYear);
        show("japanese day of year past rule", () -> pastRule.get(java.time.temporal.ChronoField.DAY_OF_YEAR));
        show("japanese day-of-year range past rule", () -> pastRule.range(java.time.temporal.ChronoField.DAY_OF_YEAR));
        show("japanese year-of-era range past rule", () -> java.time.chrono.JapaneseDate.from(LocalDate.MAX)
                .range(java.time.temporal.ChronoField.YEAR_OF_ERA));
    }
}
