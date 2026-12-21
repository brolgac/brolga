import java.util.Arrays;
import java.util.Locale;

public class LocaleCtorCase491 {
    private static void show(String label, Locale locale) {
        System.out.println(label + " -> " + locale.getLanguage() + "|" + locale.getScript() + "|"
                + locale.getCountry() + "|" + locale.getVariant() + "|" + locale.toLanguageTag()
                + "|" + locale.hashCode());
    }

    @SuppressWarnings("deprecation")
    public static void main(String[] args) {
        for (String[] pair : new String[][] {{"K", "US"}, {"KK", "US"},
                {"en", "ı"}, {"en", "İ"}, {"en", "ſ"}, {"en", "K"}}) {
            Locale locale = Locale.of(pair[0], pair[1]);
            System.out.println(Arrays.toString(pair) + " -> " + locale.getLanguage() + "|"
                    + locale.getCountry() + "|" + locale.toLanguageTag() + "|"
                    + locale.hashCode());
        }
        for (String language : new String[] {"K", "KK", "İ", "İI", "ſ", "IW", "eN"}) {
            show("ctor1:" + language, new Locale(language));
            show("of1:" + language, Locale.of(language));
        }
        for (String region : new String[] {"ı", "İ", "ſ", "K", "uS", "0K"}) {
            show("ctor2:" + region, new Locale("en", region));
            show("of2:" + region, Locale.of("en", region));
        }
        for (String variant : new String[] {"K", "KK", "İ", "ı", "ſ", "JP", "POSIX", "ı_K"}) {
            show("ctor3:" + variant, new Locale("en", "US", variant));
            show("of3:" + variant, Locale.of("en", "US", variant));
        }
        for (String[] parts : new String[][] {{"K", "ı", "İ"}, {"KK", "ſ", "K"},
                {"IW", "uS", "JP"}}) {
            String label = Arrays.toString(parts);
            show("ctor3:" + label, new Locale(parts[0], parts[1], parts[2]));
            show("of3:" + label, Locale.of(parts[0], parts[1], parts[2]));
        }
    }
}
