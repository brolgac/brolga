import java.util.IllformedLocaleException;
import java.util.Locale;

public class LocaleBuilder {
    private static void show(String name, Runnable action) {
        try {
            action.run();
            System.out.println(name + ":ok");
        } catch (Exception e) {
            int index = e instanceof IllformedLocaleException malformed ? malformed.getErrorIndex() : -1;
            System.out.println(name + ":" + e.getClass().getSimpleName() + ":" + e.getMessage() + ":" + index);
        }
    }

    public static void main(String[] args) {
        Locale.Builder builder = new Locale.Builder();
        System.out.println(builder.setLanguage("EN").setScript("lAtN").setRegion("us")
                .setVariant("POSIX").setExtension('a', "ABC_DEF").build().toLanguageTag());
        System.out.println(builder.clearExtensions().build().toLanguageTag());
        System.out.println(builder.clear().build().toLanguageTag());
        System.out.println(builder.setLanguageTag("en-US-u-ca-japanese-nu-thai").build().toLanguageTag());
        System.out.println(builder.setLocale(Locale.forLanguageTag("fr-Latn-CA-x-test")).build().toLanguageTag());
        System.out.println(builder.clear().setUnicodeLocaleKeyword("nu", "latn")
                .addUnicodeLocaleAttribute("FOO").build().toLanguageTag());
        System.out.println(builder.removeUnicodeLocaleAttribute("foo").clearExtensions().build().toLanguageTag());
        show("language", () -> new Locale.Builder().setLanguage("a"));
        show("script", () -> new Locale.Builder().setScript("Ab1d"));
        show("region", () -> new Locale.Builder().setRegion("USA"));
        show("variant", () -> new Locale.Builder().setVariant("abcde_bad"));
        show("tag", () -> new Locale.Builder().setLanguageTag("en-US-xyz"));
        show("extension", () -> new Locale.Builder().setExtension('a', "a"));
        show("locale", () -> new Locale.Builder().setLocale(Locale.of("en", "US", "BAD")));
        Locale.Builder unchanged = new Locale.Builder().setLanguage("en").setRegion("US");
        show("invalidLocale", () -> unchanged.setLocale(Locale.of("fr", "FR", "BAD")));
        System.out.println(unchanged.build().toLanguageTag());
        System.out.println(new Locale.Builder().setLanguageTag("x-private").build().toLanguageTag());
        System.out.println(new Locale.Builder().setLanguageTag("de-xyz").build().toLanguageTag());
        System.out.println(new Locale.Builder().setLanguage(null).setScript(null).setRegion(null)
                .setVariant(null).setExtension('a', null).build().toLanguageTag());
        show("tagNull", () -> new Locale.Builder().setLanguageTag(null));
        show("localeNull", () -> new Locale.Builder().setLocale(null));
        show("keywordNull", () -> new Locale.Builder().setUnicodeLocaleKeyword(null, "latn"));
        show("attributeNull", () -> new Locale.Builder().addUnicodeLocaleAttribute(null));
        show("removeNull", () -> new Locale.Builder().removeUnicodeLocaleAttribute(null));
        System.out.println(Locale.getISOCountries().length);
        for (Locale.IsoCountryCode code : Locale.IsoCountryCode.values()) {
            var countries = Locale.getISOCountries(code);
            System.out.println(code + ":" + countries.size() + ":" + countries.contains("US"));
        }
        show("countryNull", () -> Locale.getISOCountries(null));
    }
}
