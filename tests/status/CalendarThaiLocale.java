// The Buddhist calendar the JDK gives th-TH.
import java.util.Calendar;
import java.util.Locale;

public class CalendarThaiLocale {
    public static void main(String[] args) {
        try {
            System.out.println(Calendar.getInstance(Locale.of("th", "TH")).getCalendarType());
        } catch (RuntimeException e) {
            System.out.println(e);
        }
    }
}
