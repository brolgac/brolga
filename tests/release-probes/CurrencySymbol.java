import java.util.Currency;
import java.util.Locale;

public class CurrencySymbol {
    public static void main(String[] args) {
        System.out.println(Currency.getInstance("USD").getSymbol(Locale.JAPAN));
    }
}
