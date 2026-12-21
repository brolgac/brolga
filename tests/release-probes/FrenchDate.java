import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public class FrenchDate {
    public static void main(String[] args) {
        System.out.println(DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.FRANCE).format(LocalDate.of(2026, 12, 11)));
    }
}
