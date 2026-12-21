import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Currency;
import java.util.Locale;

public class CurrencyNumericRegionSymbol {
    public static void main(String[] args) {
        for (String region : new String[] {"840", "000", "419", "001", "ca", "us"}) {
            Locale locale = Locale.forLanguageTag("en-Cyrl-US-u-rg-" + region + "zzzz");
            DecimalFormatSymbols symbols = new DecimalFormatSymbols(locale);
            symbols.setCurrencySymbol("CUSTOM");
            DecimalFormat format = new DecimalFormat("\u00a40.00", symbols);
            format.setCurrency(Currency.getInstance("USD"));
            System.out.println(region + " " + format.format(2));
        }
    }
}
