// A Gregorian cutover other than 1582-10-15, pure Gregorian or pure Julian.
import java.util.Date;
import java.util.GregorianCalendar;

public class CalendarCutoverDate {
    public static void main(String[] args) {
        try {
            GregorianCalendar c = new GregorianCalendar();
            c.setGregorianChange(new Date(0));
            System.out.println(c.getGregorianChange().getTime());
        } catch (RuntimeException e) {
            System.out.println(e);
        }
    }
}
