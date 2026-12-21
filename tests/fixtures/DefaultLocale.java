import java.util.Locale;

/**
 * The default locales and the properties that name them, which the environment sets. The test
 * runs this under many environments and compares every line with the JVM's.
 */
public class DefaultLocale {
    static String describe(Locale locale) {
        return "[" + locale + "] language=" + locale.getLanguage() + " script=" + locale.getScript()
                + " country=" + locale.getCountry() + " variant=" + locale.getVariant()
                + " tag=" + locale.toLanguageTag() + " hash=" + locale.hashCode();
    }

    public static void main(String[] args) {
        System.out.println(describe(Locale.getDefault()));
        for (Locale.Category category : Locale.Category.values()) {
            System.out.println(category + " " + describe(Locale.getDefault(category)));
        }
        System.out.println("same object for default and display: "
                + (Locale.getDefault() == Locale.getDefault(Locale.Category.DISPLAY)));
        for (String suffix : new String[] {"", ".display", ".format"}) {
            for (String key : new String[] {"user.language", "user.script", "user.country", "user.variant"}) {
                System.out.println(key + suffix + "=" + System.getProperty(key + suffix));
            }
        }
        System.out.println("user.extensions=" + System.getProperty("user.extensions"));
        System.out.println("native.encoding=" + System.getProperty("native.encoding")
                + " stdout.encoding=" + System.getProperty("stdout.encoding"));
        System.out.println("\u00e9 \u20ac");
        System.out.println("round trip: " + Locale.forLanguageTag(Locale.getDefault().toLanguageTag()).equals(Locale.getDefault()));

        // The properties record how the program started, so a new default leaves them alone.
        Locale.setDefault(Locale.ROOT);
        System.out.println("[" + Locale.getDefault() + "] " + System.getProperty("user.language")
                + " [" + Locale.getDefault(Locale.Category.FORMAT) + "]");
        Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("sr-Latn-RS"));
        System.out.println(describe(Locale.getDefault(Locale.Category.FORMAT)) + " "
                + describe(Locale.getDefault(Locale.Category.DISPLAY)));
    }
}
