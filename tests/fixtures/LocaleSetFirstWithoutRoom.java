import java.util.Locale;

/**
 * Setting the default does not read the environment, so it works on a heap too small for the
 * read, here one whose locale has a very long variant.
 */
public class LocaleSetFirstWithoutRoom {
    public static void main(String[] args) {
        System.out.println((int) "I".toLowerCase().charAt(0));
        Locale.setDefault(Locale.ROOT);
        System.out.println((int) "I".toLowerCase().charAt(0));
        System.out.println(Locale.getDefault() == Locale.ROOT);
        System.out.println(Locale.getDefault(Locale.Category.FORMAT) == Locale.ROOT);
        Locale.setDefault(Locale.of("tr", "TR"));
        System.out.println((int) "I".toLowerCase().charAt(0));
        System.out.println(Locale.getDefault());
    }
}
