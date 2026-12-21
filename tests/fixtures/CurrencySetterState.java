import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Currency;
import java.util.Locale;

public class CurrencySetterState {
    interface Call { Object run(); }

    private static void show(String kind, String label, Locale locale, Call call) {
        try {
            System.out.println("[" + kind + "] " + label + " | " + call.run());
        } catch (UnsupportedOperationException e) {
            String message = e.getMessage();
            System.out.println("[" + kind + "] " + label + " | "
                    + (message != null && message.contains(locale.toString())
                            && message.contains("Unicode key cu")
                            ? "THROWS UnsupportedOperationException" : "WRONG EXCEPTION MESSAGE"));
        }
    }

    private static DecimalFormatSymbols changed(Locale locale, boolean custom) {
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(locale);
        if (custom) {
            symbols.setCurrencySymbol("CUSTOM");
        } else {
            symbols.setCurrency(Currency.getInstance("USD"));
        }
        symbols.setInternationalCurrencySymbol("EUR");
        return symbols;
    }

    public static void main(String[] args) {
        Locale locale = Locale.forLanguageTag("en-US-u-cu-eur");
        for (boolean custom : new boolean[] {false, true}) {
            String label = custom ? "custom then EUR" : "USD then EUR";
            show("N", label + " code", locale,
                    () -> changed(locale, custom).getInternationalCurrencySymbol());
            show("M", label + " symbol", locale,
                    () -> changed(locale, custom).getCurrencySymbol());
            show("M", label + " currency", locale,
                    () -> changed(locale, custom).getCurrency());
            show("M", label + " price", locale,
                    () -> new DecimalFormat("\u00a40", changed(locale, custom)).format(2));
        }
        show("N", "invalid keeps currency", locale, () -> {
            DecimalFormatSymbols symbols = new DecimalFormatSymbols(locale);
            symbols.setCurrency(Currency.getInstance("USD"));
            symbols.setInternationalCurrencySymbol("ZZZ");
            return symbols.getInternationalCurrencySymbol() + ":" + symbols.getCurrency()
                    + ":" + symbols.getCurrencySymbol();
        });
        show("N", "unequal after restore", locale, () -> {
            DecimalFormatSymbols first = new DecimalFormatSymbols(locale);
            DecimalFormatSymbols second = (DecimalFormatSymbols) first.clone();
            first.setCurrencySymbol("CUSTOM");
            second.setCurrencySymbol("CUSTOM");
            first.setCurrency(Currency.getInstance("USD"));
            first.setCurrencySymbol("CUSTOM");
            return first.equals(second);
        });
    }
}
