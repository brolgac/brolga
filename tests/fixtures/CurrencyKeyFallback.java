import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.util.Currency;
import java.util.Locale;
import java.util.Scanner;

public class CurrencyKeyFallback {
    public static void main(String[] args) {
        for (String tag : new String[] {
                "en-Cyrl-US-u-rg-uszzzz", "en-Dsrt-US-u-rg-uszzzz",
                "en-Cyrl-US-u-cu-usd", "en-Dsrt-US-u-cu-usd"}) {
            Locale locale = Locale.forLanguageTag(tag);
            DecimalFormatSymbols symbols = new DecimalFormatSymbols(locale);
            System.out.println(tag + "|" + Currency.getInstance("USD").getSymbol(locale)
                    + "|" + symbols.getCurrencySymbol()
                    + "|" + new DecimalFormat("\u00a40", symbols).format(2));
        }
        for (String tag : new String[] {
                "en-Cyrl-US-u-rg-dezzzz", "en-Dsrt-US-u-rg-dezzzz"}) {
            Locale locale = Locale.forLanguageTag(tag);
            System.out.println(tag + "|" + NumberFormat.getNumberInstance(locale).format(1234.5)
                    + "|" + new Scanner("1,234.5").useLocale(locale).nextDouble());
        }
        for (String tag : new String[] {
                "en-u-rg-gbzzzz", "en-u-rg-dezzzz", "en-u-rg-cazzzz",
                "en-u-rg-gbzzzz-cu-usd", "und-u-rg-uszzzz"}) {
            Locale locale = Locale.forLanguageTag(tag);
            System.out.println(tag + "|" + Currency.getInstance("USD").getSymbol(locale));
        }
        for (String tag : new String[] {"en-US-u-rg-001zzzz", "en-US-u-rg-419zzzz"}) {
            Locale locale = Locale.forLanguageTag(tag);
            DecimalFormatSymbols symbols = new DecimalFormatSymbols(locale);
            System.out.println(tag + "|" + NumberFormat.getIntegerInstance(locale).format(-1234567)
                    + "|" + new Scanner("1,234").useLocale(locale).nextInt()
                    + "|" + symbols.getCurrencySymbol() + "|" + symbols.getCurrency());
        }
        for (String tag : new String[] {"en-u-rg-001zzzz", "en-u-rg-419zzzz"}) {
            Locale locale = Locale.forLanguageTag(tag);
            String selection;
            try {
                selection = String.valueOf(Currency.getInstance(locale));
            } catch (IllegalArgumentException e) {
                selection = e.getClass().getSimpleName();
            }
            System.out.println(tag + "|" + selection + "|"
                    + Currency.getInstance("USD").getSymbol(locale));
        }
        Locale canada = Locale.forLanguageTag("en-US-u-rg-cazzzz");
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(canada);
        System.out.println("CA|" + symbols.getCurrencySymbol()
                + "|" + new DecimalFormat("\u00a40", symbols).format(2));
        for (String tag : new String[] {"en-US", "en-US-u-cu-eur", "en-US-u-rg-gbzzzz"}) {
            Locale locale = Locale.forLanguageTag(tag);
            DecimalFormatSymbols left = new DecimalFormatSymbols(locale);
            DecimalFormatSymbols right = (DecimalFormatSymbols) left.clone();
            left.setInternationalCurrencySymbol("EUR");
            right.setInternationalCurrencySymbol("GBP");
            left.setInternationalCurrencySymbol("ZZZ");
            right.setInternationalCurrencySymbol("ZZZ");
            System.out.println(tag + "|" + left.equals(right));
        }
    }
}
