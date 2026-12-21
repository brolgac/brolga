import java.util.Locale;

/**
 * The first use of Locale sets the two category defaults. The case mappings and the plain
 * default stay with the environment's locale.
 */
public class LocaleSetCategoryFirst {
    public static void main(String[] args) {
        Locale.setDefault(Locale.Category.DISPLAY, Locale.ROOT);
        Locale.setDefault(Locale.Category.FORMAT, Locale.ROOT);
        System.out.println("TITLE".toLowerCase() + " " + "i".toUpperCase());
        System.out.println("[" + Locale.getDefault() + "] [" + Locale.getDefault(Locale.Category.DISPLAY)
                + "] [" + Locale.getDefault(Locale.Category.FORMAT) + "]");
    }
}
