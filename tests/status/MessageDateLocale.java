import java.text.MessageFormat;
import java.util.Date;
import java.util.Locale;

/**
 * A plain {0} element given a Date, in locales without date formatting data: the JVM formats it
 * in the locale's short styles, and brolgac throws, as for a date element. Before date elements
 * were supported, brolgac printed Date.toString() here.
 */
public class MessageDateLocale {
    public static void main(String[] args) {
        for (Locale locale : new Locale[] {Locale.UK, Locale.FRANCE, Locale.GERMANY}) {
            try {
                MessageFormat message = new MessageFormat("at {0}", locale);
                System.out.println(locale + ": " + message.format(new Object[] {new Date(0)}));
            } catch (RuntimeException e) {
                System.out.println(locale + ": " + e);
            }
        }
    }
}
