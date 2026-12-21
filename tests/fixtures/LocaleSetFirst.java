import java.util.Locale;

/**
 * The first use of Locale sets the default. The case mappings then follow the new locale, and
 * the environment's locale does not come back.
 */
public class LocaleSetFirst {
    public static void main(String[] args) {
        Locale.setDefault(Locale.ROOT);
        System.out.println("TITLE".toLowerCase() + " " + "i".toUpperCase());
        System.out.println("[" + Locale.getDefault() + "] [" + Locale.getDefault(Locale.Category.FORMAT) + "]");
    }
}
