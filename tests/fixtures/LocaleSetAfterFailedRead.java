import java.util.Locale;

/**
 * Once reading the default has failed, the plain setter throws, and the case mappings keep the
 * language they had.
 */
public class LocaleSetAfterFailedRead {
    public static void main(String[] args) {
        System.out.println((int) "I".toLowerCase().charAt(0));
        try {
            Locale.getDefault();
            System.out.println("read");
        } catch (OutOfMemoryError e) {
            System.out.println("out of memory");
        }
        try {
            Locale.setDefault(Locale.of("tr", "TR"));
            System.out.println("set");
        } catch (NoClassDefFoundError e) {
            System.out.println("not set");
        }
        System.out.println((int) "I".toLowerCase().charAt(0));
    }
}
