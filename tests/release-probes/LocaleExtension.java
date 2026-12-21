import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;

public class LocaleExtension {
    public static void main(String[] args) {
        Locale british = Locale.forLanguageTag("en-US-u-rg-gbzzzz");
        System.out.println(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(british).format(LocalDate.of(2026, 12, 11)));
    }
}
