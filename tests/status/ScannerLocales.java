import java.util.Locale;
import java.util.Scanner;

// The number forms of a locale the library has no data for.
public class ScannerLocales {
    public static void main(String[] args) {
        Scanner s = new Scanner("1.000,5").useLocale(Locale.GERMANY);
        System.out.println(s.nextDouble());
    }
}
