// Date-time text and a time zone name in a locale other than root and English.
import java.time.Month;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.util.Locale;

public class TimeLocaleText {
    public static void main(String[] args) {
        try {
            System.out.println(Month.MAY.getDisplayName(TextStyle.FULL, Locale.FRANCE));
        } catch (RuntimeException e) {
            System.out.println(e);
        }
        try {
            System.out.println(ZoneId.of("Europe/Paris").getDisplayName(TextStyle.FULL, Locale.FRANCE));
        } catch (RuntimeException e) {
            System.out.println(e);
        }
    }
}
