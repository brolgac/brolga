import java.util.Locale;

public class LocaleExtensionIdentity {
    public static void main(String[] args) {
        String[] tags = {"en-US-u-nu-thai", "en-US-u-foo-ca-japanese-nu-thai",
                "en-US-a-abc-u-nu-thai-x-foo", "x-abc", "en-US-x-lvariant-TEST",
                "en-US-x-abc-lvariant-TEST", "en-US-u-nu-thai-u-ca-japanese",
                "en-US-u-nu", "en-US-u-foo-foo-nu-thai", "en-US-x-foo-u-bar",
                "en-US-a", "en-US-u-12-abc", "en-US-u-nu-abc-ca-buddhist"};
        for (String tag : tags) {
            Locale locale = Locale.forLanguageTag(tag);
            System.out.println(tag + "|" + locale + "|" + locale.toLanguageTag() + "|"
                    + locale.hashCode() + "|" + locale.getExtensionKeys() + "|"
                    + locale.getExtension('x') + "|" + locale.getUnicodeLocaleAttributes() + "|"
                    + locale.getUnicodeLocaleKeys() + "|" + locale.getUnicodeLocaleType("nu") + "|"
                    + locale.stripExtensions().toLanguageTag());
        }
        for (Locale locale : new Locale[] {new Locale("ja", "JP", "JP"),
                new Locale("th", "TH", "TH")}) {
            System.out.println(locale + "|" + locale.toLanguageTag() + "|" + locale.hashCode()
                    + "|" + locale.getUnicodeLocaleKeys());
        }
        System.out.println(Locale.US.equals(Locale.forLanguageTag("en-US-u-nu-thai")));
    }
}
