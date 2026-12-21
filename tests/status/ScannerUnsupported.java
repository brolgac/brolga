import java.util.Locale;
import java.util.Scanner;

// Scanner members outside the supported slice: find and skip, radixes, locales.
public class ScannerUnsupported {
    public static void main(String[] args) {
        Scanner s = new Scanner("ab12 ff");
        System.out.println(s.findInLine("\\d+"));
        System.out.println(s.nextInt(16));
        s.useLocale(Locale.GERMANY);
        s.skip("\\s*");
    }
}
