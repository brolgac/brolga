import java.text.*;
import java.util.*;
public class Error819 {
    public static void main(String[] args) {
        for (String tag : new String[]{"en-US", "en-Latn-US", "und", "en-Dsrt-US"}) {
            NumberFormat f = NumberFormat.getCurrencyInstance(Locale.forLanguageTag(tag));
            f.setCurrency(Currency.getInstance("USD"));
            String text = f.format(0).replace('0', 'x');
            ParsePosition p = new ParsePosition(0);
            System.out.println(tag + " " + text + " " + f.parse(text, p) + " " + p.getIndex() + " " + p.getErrorIndex());
        }
    }
}
