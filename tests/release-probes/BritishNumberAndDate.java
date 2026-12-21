import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public class BritishNumberAndDate {
    public static void main(String[] args) {
        System.out.println(DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.UK).format(LocalDate.of(2026, 12, 11)));
        System.out.println(String.format(Locale.UK, "%,.2f", 1234.5));
    }
}
