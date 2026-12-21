// A localized date format (FormatStyle) in a locale this build has no data for.
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;

public class TimeLocalizedFormats {
    public static void main(String[] args) {
        try {
            System.out.println(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.FRANCE).format(LocalDate.of(2024, 2, 29)));
        } catch (RuntimeException e) {
            System.out.println(e);
        }
    }
}
