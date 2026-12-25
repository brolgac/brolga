// A field cleared after getTimeInMillis, with no field read in between.
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.TimeZone;

public class CalendarClearAfterMillis {
    static GregorianCalendar calendar(String zone) {
        GregorianCalendar c = new GregorianCalendar(TimeZone.getTimeZone(zone), Locale.US);
        c.clear();
        return c;
    }

    public static void main(String[] args) {
        GregorianCalendar c = calendar("UTC");
        c.set(Calendar.DAY_OF_YEAR, 100);
        c.getTimeInMillis();
        c.clear(Calendar.DAY_OF_YEAR);
        System.out.println(c.getTimeInMillis());
    }
}
