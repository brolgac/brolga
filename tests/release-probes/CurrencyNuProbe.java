import java.text.NumberFormat;
import java.text.ParsePosition;
import java.util.Currency;
import java.util.Locale;

public class CurrencyNuProbe {
    public static void main(String[] args) {
        for (String suffix : new String[] {"", "-u-nu-latn", "-u-nu-arab", "-u-nu-arabext",
                "-u-nu-thai", "-u-nu-deva", "-u-nu-fullwide"}) {
            String inputTag = "en-Dsrt-US" + suffix;
            Locale locale = Locale.forLanguageTag(inputTag);
            NumberFormat format = NumberFormat.getCurrencyInstance(locale);
            format.setCurrency(Currency.getInstance("USD"));
            String made = format.format(1);
            ParsePosition position = new ParsePosition(0);
            Number parsed = format.parse("US$\u00a01.00", position);
            System.out.println(inputTag + "|" + locale.toLanguageTag() + "|format=" + made + "|parse=" + parsed + "/" + position.getIndex()
                    + "/" + position.getErrorIndex());
        }
    }
}
