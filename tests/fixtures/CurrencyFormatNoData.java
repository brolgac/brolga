import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.util.Locale;

/**
 * Where the library has no data for a locale, an amount is not formatted with the ISO 4217 code
 * in place of the symbol: NumberFormat.getCurrencyInstance and new DecimalFormatSymbols throw
 * UnsupportedOperationException, although Currency.getSymbol answers with the code. The JVM has
 * data for these locales and formats the amount, so this is our own behaviour and not parity.
 */
public class CurrencyFormatNoData {
    public static void main(String[] args) {
        for (String tag : new String[] {"de-DE", "en-GB", "fr-FR"}) {
            Locale locale = Locale.forLanguageTag(tag);
            try {
                System.out.println(tag + " format " + NumberFormat.getCurrencyInstance(locale).format(12.5));
            } catch (UnsupportedOperationException e) {
                System.out.println(tag + " format throws UnsupportedOperationException");
            }
            try {
                System.out.println(tag + " symbols " + new DecimalFormatSymbols(locale).getCurrencySymbol());
            } catch (UnsupportedOperationException e) {
                System.out.println(tag + " symbols throws UnsupportedOperationException");
            }
        }
    }
}
