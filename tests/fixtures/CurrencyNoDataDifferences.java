import java.util.Currency;
import java.util.Locale;

/**
 * Where the library has no data for a locale, Currency answers with the ISO 4217 code, which the
 * API documents for a symbol or name that cannot be determined. The JVM has data for these
 * locales and prints their text instead: the symbol of USD is "$US" in fr-FR and "US$" in en-GB,
 * and the name of USD is French, German and Japanese in fr-FR, de and ja-JP. The name of XXX is
 * translated in those three too. In en-GB the name is the English one here as well.
 */
public class CurrencyNoDataDifferences {
    public static void main(String[] args) {
        for (String tag : new String[] {"fr-FR", "de", "ja-JP", "en-GB"}) {
            Locale locale = Locale.forLanguageTag(tag);
            for (String code : new String[] {"USD", "XXX"}) {
                Currency currency = Currency.getInstance(code);
                System.out.println(tag + " " + code + " symbol " + currency.getSymbol(locale)
                        + " name " + currency.getDisplayName(locale));
            }
        }
    }
}
