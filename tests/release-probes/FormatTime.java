import java.time.LocalDate;
import java.util.Locale;

public class FormatTime {
    public static void main(String[] args) {
        try {
            System.out.println("date " + String.format(Locale.US, "%tB", LocalDate.of(2024, 3, 11)));
        } catch (RuntimeException e) {
            System.out.println("date " + e.getClass().getSimpleName());
        }
        try {
            System.out.println("long " + String.format(Locale.US, "%tB", 0L));
        } catch (RuntimeException e) {
            System.out.println("long " + e.getClass().getSimpleName());
        }
    }
}
