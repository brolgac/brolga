import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;

public class DefaultLocaleDate {
    public static void main(String[] args) {
        System.out.println(Locale.getDefault() + " " + DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).format(LocalDate.of(2026, 12, 11)));
    }
}
