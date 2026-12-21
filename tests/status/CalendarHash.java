import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.TimeZone;

/** The hash code of a calendar. */
public class CalendarHash {
    public static void main(String[] args) {
        GregorianCalendar calendar = new GregorianCalendar(TimeZone.getTimeZone("UTC"), Locale.US);
        calendar.setTimeInMillis(0);
        System.out.println(calendar.hashCode());
    }
}
