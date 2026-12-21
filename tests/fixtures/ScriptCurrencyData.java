import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.text.ParsePosition;
import java.util.Currency;
import java.util.Locale;

public class ScriptCurrencyData {
    private static void failedParse(String tag, NumberFormat format, String input) {
        ParsePosition position = new ParsePosition(0);
        Number parsed = format.parse(input, position);
        System.out.println("failed:" + tag + ":" + input + ":" + parsed + ":"
                + position.getIndex() + ":" + position.getErrorIndex());
    }

    public static void main(String[] args) {
        for (String tag : new String[] {"en-Dsrt-US", "en-Cyrl-US", "und-Dsrt", "en-US", "und"}) {
            Locale locale = Locale.forLanguageTag(tag);
            DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance(locale);
            System.out.println(tag + ":" + symbols.getCurrencySymbol() + ":"
                    + symbols.getInternationalCurrencySymbol());
            for (String code : new String[] {"USD", "XXX"}) {
                Currency currency = Currency.getInstance(code);
                NumberFormat format = NumberFormat.getCurrencyInstance(locale);
                format.setCurrency(currency);
                String text = format.format(1234.5);
                ParsePosition position = new ParsePosition(0);
                Number parsed = format.parse(text, position);
                System.out.println(tag + ":" + code + ":" + currency.getSymbol(locale) + ":"
                        + currency.getDisplayName(locale) + ":" + text + ":" + parsed + ":"
                        + position.getIndex() + ":" + position.getErrorIndex());
            }
        }
        for (String tag : new String[] {"en-Dsrt-US", "en-Cyrl-US", "und-Dsrt"}) {
            Locale locale = Locale.forLanguageTag(tag);
            NumberFormat currency = NumberFormat.getCurrencyInstance(locale);
            failedParse(tag, currency, "bad");
            failedParse(tag, currency, "US$\u00a0x");
            failedParse(tag, currency, "");
            DecimalFormat custom = (DecimalFormat) NumberFormat.getInstance(locale);
            custom.applyPattern("\u00a40.00");
            custom.setCurrency(Currency.getInstance("USD"));
            failedParse(tag + ":custom", custom, "US$ 1.00");
        }
        System.out.println(Currency.getInstance("USD").getDisplayName(Locale.forLanguageTag("en-Dsrt-GB")));
        Locale britishScript = Locale.forLanguageTag("en-Dsrt-GB");
        try {
            Currency.getInstance(britishScript);
            System.out.println("missing-currency:ok");
        } catch (UnsupportedOperationException e) {
            System.out.println("missing-currency:" + (e.getMessage().contains(britishScript.toString()) ? "ok" : "bad"));
        }
    }
}
