import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.TextStyle;
import java.time.temporal.ChronoField;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.TemporalField;
import java.util.Locale;

// Prints the text java.time gives for each field and style that SimpleDateTimeTextProvider
// serves, in the root locale and three English ones. classlib's English tables in that class are
// copied from this output on OpenJDK 25.
//
// Run: java tests/probes/TimeText.java
public class TimeText {
    private static final Locale[] LOCALES = {Locale.ROOT, Locale.ENGLISH, Locale.US, Locale.UK};

    private static String text(TemporalField field, TextStyle style, Locale locale, TemporalAccessor t) {
        return new DateTimeFormatterBuilder().appendText(field, style).toFormatter(locale).format(t);
    }

    private static void row(String name, TemporalField field, TemporalAccessor[] values) {
        for (Locale locale : LOCALES) {
            for (TextStyle style : TextStyle.values()) {
                StringBuilder sb = new StringBuilder();
                for (TemporalAccessor t : values) {
                    sb.append(sb.length() == 0 ? "" : " | ").append(text(field, style, locale, t));
                }
                System.out.println(name + " [" + locale + "] " + style + ": " + sb);
            }
        }
    }

    public static void main(String[] args) {
        TemporalAccessor[] months = new TemporalAccessor[12];
        for (int m = 1; m <= 12; m++) {
            months[m - 1] = LocalDate.of(2024, m, 1);
        }
        TemporalAccessor[] days = new TemporalAccessor[7];
        for (int d = 0; d < 7; d++) {
            days[d] = LocalDate.of(2024, 1, 1 + d); // 2024-01-01 is a Monday
        }
        TemporalAccessor[] halves = {LocalTime.of(9, 0), LocalTime.of(21, 0)};
        TemporalAccessor[] eras = {LocalDate.of(-5, 1, 1), LocalDate.of(2024, 1, 1)};
        TemporalAccessor[] quarters = {
            LocalDate.of(2024, 1, 1), LocalDate.of(2024, 4, 1), LocalDate.of(2024, 7, 1), LocalDate.of(2024, 10, 1)
        };
        row("MONTH_OF_YEAR", ChronoField.MONTH_OF_YEAR, months);
        row("DAY_OF_WEEK", ChronoField.DAY_OF_WEEK, days);
        row("AMPM_OF_DAY", ChronoField.AMPM_OF_DAY, halves);
        row("ERA", ChronoField.ERA, eras);
        row("QUARTER_OF_YEAR", IsoFields.QUARTER_OF_YEAR, quarters);
    }
}
