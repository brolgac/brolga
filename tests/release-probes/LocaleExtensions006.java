import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;

public class LocaleExtensions006 {
    public static void main(String[] args) {
        for (String tag : new String[] {"en-US-u-rg-gbzzzz", "en-US-u-nu-thai", "en-US-u-ca-buddhist",
                "en-US-a-abc", "en-US-x-abc", "x-abc", "en-US-x-lvariant-TEST"}) {
            Locale locale = Locale.forLanguageTag(tag);
            System.out.println(tag + "|" + locale.toLanguageTag() + "|" + locale.hasExtensions()
                    + "|" + locale.stripExtensions().toLanguageTag());
        }
        for (Locale locale : new Locale[] {new Locale("ja", "JP", "JP"), new Locale("th", "TH", "TH")}) {
            System.out.println("legacy|" + locale.toLanguageTag() + "|" + locale.hasExtensions());
        }
        Locale plain = Locale.forLanguageTag("en-US");
        Locale extended = Locale.forLanguageTag("en-US-u-nu-thai");
        System.out.println("equals|en-US|en-US-u-nu-thai|" + plain.equals(extended));
        LocalDate date = LocalDate.of(2026, 12, 11);
        for (String tag : new String[] {"en-US-u-rg-gbzzzz", "en-GB"}) {
            Locale locale = Locale.forLanguageTag(tag);
            System.out.println("date|" + tag + "|"
                    + DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale).format(date));
        }
    }
}
