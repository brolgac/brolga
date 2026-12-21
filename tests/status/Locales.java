// Formatting with a locale other than root, English and US English.
import java.util.Locale;

public class Locales {
    public static void main(String[] args) {
        try {
            System.out.println(String.format(Locale.GERMANY, "%,d", 1234567));
        } catch (RuntimeException e) {
            System.out.println(e);
        }
    }
}
