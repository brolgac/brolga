import java.util.Currency;
import java.util.Locale;

public class CurrencyNames {
    public static void main(String[] args) {
        Currency usd = Currency.getInstance("USD");
        System.out.println(usd.getDisplayName(Locale.JAPAN));
        System.out.println(usd.getSymbol(Locale.UK));
    }
}
