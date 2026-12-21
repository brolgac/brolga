import java.text.NumberFormat;
import java.util.Locale;

public class CurrencyRootMessage {
    public static void main(String[] args) {
        try {
            NumberFormat.getCurrencyInstance(Locale.forLanguageTag("und-u-cu-eur"));
        } catch (UnsupportedOperationException e) {
            System.out.println(e.getMessage());
        }
    }
}
