// Date formats in locales other than root, English and US English, and root-locale zone names.
import java.text.DateFormat;
import java.text.DateFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public class SimpleDateFormatLocales {
    public static void main(String[] args) {
        Date when = new Date(1704447015123L);
        for (Locale locale : new Locale[] {Locale.UK, Locale.GERMANY}) {
            try {
                DateFormat format = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale);
                format.setTimeZone(TimeZone.getTimeZone("UTC"));
                System.out.println(locale + ": " + format.format(when));
            } catch (RuntimeException e) {
                System.out.println(locale + ": " + e);
            }
        }
        try {
            SimpleDateFormat root = new SimpleDateFormat("HH:mm zzzz", Locale.ROOT);
            root.setTimeZone(TimeZone.getTimeZone("America/New_York"));
            System.out.println("root: " + root.format(when));
        } catch (RuntimeException e) {
            System.out.println("root: " + e);
        }
        try {
            System.out.println("root zone rows: " + DateFormatSymbols.getInstance(Locale.ROOT).getZoneStrings().length);
        } catch (RuntimeException e) {
            System.out.println("root zone rows: " + e);
        }
    }
}
