import java.util.Locale;

/**
 * Lithuanian upper-casing drops a U+0307 that follows "i" and then the subscript i (U+1D62) on
 * the JVM, in a context the Unicode rules do not describe. The library keeps the mark.
 */
public class LocaleCase {
    static String escape(String s) {
        StringBuilder out = new StringBuilder();
        for (char c : s.toCharArray()) {
            out.append(c < 128 ? String.valueOf(c) : String.format("\\u%04X", (int) c));
        }
        return out.toString();
    }

    public static void main(String[] args) {
        Locale lt = Locale.forLanguageTag("lt");
        System.out.println("lt upper: " + escape("i\u1D62\u0307".toUpperCase(lt)));
        System.out.println("lt upper: " + escape("i\u2071\u0307".toUpperCase(lt)));
    }
}
