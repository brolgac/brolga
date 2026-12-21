import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.util.Currency;
import java.util.Locale;

public class CurrencySymbolState {
    private static final Currency USD = Currency.getInstance("USD");
    private static final Currency OTHER = Currency.getInstance("XXX");

    private static void show(String label, DecimalFormatSymbols symbols) {
        System.out.println(label + " " + symbols.getInternationalCurrencySymbol() + " "
                + symbols.getCurrencySymbol() + " " + symbols.getCurrency().getCurrencyCode() + " "
                + symbols.equals(new DecimalFormatSymbols(Locale.US)) + " "
                + (symbols.hashCode() == new DecimalFormatSymbols(Locale.US).hashCode()));
    }

    private static void price(String label, DecimalFormat format) {
        show(label, format.getDecimalFormatSymbols());
        System.out.println(label + " " + format.format(2));
    }

    public static void main(String[] args) {
        for (String operation : new String[] {"symbols same", "symbols other", "iso same", "iso other",
                "format same", "format other", "number same", "number other", "copy", "clone", "pattern"}) {
            DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.US);
            symbols.setCurrencySymbol("CUSTOM");
            DecimalFormat format = new DecimalFormat("\u00a40.00", symbols);
            switch (operation) {
                case "symbols same": symbols.setCurrency(USD); show(operation, symbols); break;
                case "symbols other": symbols.setCurrency(OTHER); show(operation, symbols); break;
                case "iso same": symbols.setInternationalCurrencySymbol("USD"); show(operation, symbols); break;
                case "iso other": symbols.setInternationalCurrencySymbol("XXX"); show(operation, symbols); break;
                case "format same": format.setCurrency(USD); price(operation, format); break;
                case "format other": format.setCurrency(OTHER); price(operation, format); break;
                case "number same": ((NumberFormat) format).setCurrency(USD); price(operation, format); break;
                case "number other": ((NumberFormat) format).setCurrency(OTHER); price(operation, format); break;
                case "copy": format.setDecimalFormatSymbols(format.getDecimalFormatSymbols());
                    format.setCurrency(USD); price(operation, format); break;
                case "clone": format = (DecimalFormat) format.clone();
                    format.setCurrency(USD); price(operation, format); break;
                case "pattern": format.applyPattern("\u00a4\u00a40.0");
                    format.setCurrency(USD); price(operation, format); break;
                default: throw new AssertionError(operation);
            }
        }
        DecimalFormatSymbols later = new DecimalFormatSymbols(Locale.US);
        later.setCurrency(OTHER);
        later.setCurrencySymbol("LATER");
        show("symbol after currency", later);
        later.setInternationalCurrencySymbol("USD");
        show("iso after symbol", later);
        later.setCurrencySymbol("LATER");
        later.setCurrency(USD);
        show("currency after symbol", later);
    }
}
