import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Currency;
import java.util.Locale;

public class CurrencySymbolSubclass {
    static class Symbols extends DecimalFormatSymbols {
        Symbols() {
            super(Locale.US);
        }

        @Override
        public Currency getCurrency() {
            return Currency.getInstance("XXX");
        }
    }

    public static void main(String[] args) {
        Symbols symbols = new Symbols();
        symbols.setCurrencySymbol("CUSTOM");
        DecimalFormat format = new DecimalFormat("\u00a40.00", symbols);
        format.setCurrency(Currency.getInstance("USD"));
        System.out.println(format.format(2));
    }
}
