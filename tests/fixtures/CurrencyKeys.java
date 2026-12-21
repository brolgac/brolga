import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.util.Currency;
import java.util.Locale;

public class CurrencyKeys {
    interface Call { Object run(); }

    private static void show(String kind, String label, Locale locale, Call call) {
        try {
            System.out.println("[" + kind + "] " + label + " | " + call.run());
        } catch (UnsupportedOperationException e) {
            String message = e.getMessage();
            String key = locale.getUnicodeLocaleType("cu") != null ? "cu" : "rg";
            System.out.println("[" + kind + "] " + label + " | "
                    + (message != null && message.contains(locale.toString())
                            && message.contains("Unicode key " + key)
                            ? "THROWS UnsupportedOperationException" : "WRONG EXCEPTION MESSAGE"));
        }
    }

    public static void main(String[] args) {
        for (String tag : new String[] {"en-US-u-cu-eur", "en-US-u-rg-gbzzzz",
                "en-US-u-cu-usd", "en-US-u-rg-uszzzz"}) {
            Locale locale = Locale.forLanguageTag(tag);
            String kind = tag.endsWith("eur") || tag.endsWith("gbzzzz") ? "M" : "N";
            show("N", tag + " number", locale,
                    () -> NumberFormat.getNumberInstance(locale).format(1234.5));
            show(kind, tag + " symbol", locale,
                    () -> new DecimalFormatSymbols(locale).getCurrencySymbol());
            show(kind, tag + " code", locale,
                    () -> new DecimalFormatSymbols(locale).getInternationalCurrencySymbol());
            show(kind, tag + " currency", locale,
                    () -> new DecimalFormatSymbols(locale).getCurrency());
            show(kind, tag + " pattern", locale,
                    () -> new DecimalFormat("\u00a4#,##0.00", new DecimalFormatSymbols(locale))
                            .format(1234.5));
            show(kind, tag + " factory", locale,
                    () -> NumberFormat.getCurrencyInstance(locale).format(1234.5));
            show(kind, tag + " selection", locale, () -> Currency.getInstance(locale));
            show(tag.endsWith("gbzzzz") ? "M" : "N", tag + " USD symbol", locale,
                    () -> Currency.getInstance("USD").getSymbol(locale));
            show(tag.endsWith("gbzzzz") ? "M" : "N", tag + " set USD", locale, () -> {
                DecimalFormatSymbols symbols = new DecimalFormatSymbols(locale);
                symbols.setCurrency(Currency.getInstance("USD"));
                return symbols.getCurrencySymbol();
            });
            show(tag.endsWith("gbzzzz") ? "M" : "N", tag + " set ISO USD", locale, () -> {
                DecimalFormatSymbols symbols = new DecimalFormatSymbols(locale);
                symbols.setInternationalCurrencySymbol("USD");
                return symbols.getCurrencySymbol();
            });
        }
    }
}
