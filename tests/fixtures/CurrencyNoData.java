import java.util.Currency;
import java.util.Locale;

/**
 * Currency.getSymbol and getDisplayName answer for every locale and never throw for one the
 * library has no data for. The API documents the ISO 4217 code as the answer when no symbol can
 * be determined.
 *
 * The no-data cases are chosen so that the JVM also prints the code. The JVM returns a code only
 * for a locale that has data but no entry for the currency: af, ca, en-AU and es-BO print "USD"
 * as the symbol of USD, and cs, de and ja-JP print "XXX" as the symbol of XXX, while this
 * library has no data for any of those locales. The JVM never prints the code as the display
 * name of USD or XXX in any locale, so display names are compared only for locales with data.
 */
public class CurrencyNoData {
    private static String ascii(String text) {
        StringBuilder out = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (c < 0x7f && c >= 0x20) {
                out.append(c);
            } else {
                out.append(String.format("\\u%04x", (int) c));
            }
        }
        return out.toString();
    }

    private static void show(String code, Locale locale, boolean name) {
        Currency currency = Currency.getInstance(code);
        String shown = locale.toLanguageTag();
        System.out.println(code + " symbol " + shown + ": " + ascii(currency.getSymbol(locale)));
        if (name) {
            System.out.println(code + " name " + shown + ": " + ascii(currency.getDisplayName(locale)));
        }
    }

    public static void main(String[] args) {
        for (String tag : new String[] {"", "en", "en-US"}) {
            show("USD", Locale.forLanguageTag(tag), true);
            show("XXX", Locale.forLanguageTag(tag), true);
        }
        for (String tag : new String[] {"af", "ca", "en-AU", "es-BO"}) {
            show("USD", Locale.forLanguageTag(tag), false);
        }
        for (String tag : new String[] {"cs", "de", "ja-JP"}) {
            show("XXX", Locale.forLanguageTag(tag), false);
        }
        Locale.setDefault(Locale.Category.DISPLAY, Locale.forLanguageTag("af"));
        System.out.println("USD default symbol: " + Currency.getInstance("USD").getSymbol());
        Locale.setDefault(Locale.Category.DISPLAY, Locale.forLanguageTag("de"));
        System.out.println("XXX default symbol: " + Currency.getInstance("XXX").getSymbol());
    }
}
