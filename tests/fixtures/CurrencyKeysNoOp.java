import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.util.Currency;
import java.util.Locale;

public class CurrencyKeysNoOp {
    public static void main(String[] args) {
        for (String tag : new String[] {"en-US", "en-US-u-cu-usd", "en-US-u-rg-uszzzz"}) {
            Locale locale = Locale.forLanguageTag(tag);
            DecimalFormatSymbols symbols = new DecimalFormatSymbols(locale);
            System.out.println(tag + ":" + NumberFormat.getNumberInstance(locale).format(1234.5)
                    + ":" + NumberFormat.getCurrencyInstance(locale).format(1234.5)
                    + ":" + symbols.getCurrencySymbol()
                    + ":" + symbols.getInternationalCurrencySymbol()
                    + ":" + symbols.getCurrency()
                    + ":" + Currency.getInstance(locale)
                    + ":" + Currency.getInstance("USD").getSymbol(locale)
                    + ":" + new DecimalFormat("\u00a4#,##0.00", symbols).format(1234.5));
        }
        for (String tag : new String[] {"en-US-u-cu-eur", "en-US-u-rg-gbzzzz"}) {
            Locale locale = Locale.forLanguageTag(tag);
            System.out.println(tag + ":" + NumberFormat.getNumberInstance(locale).format(1234.5));
        }
    }
}
