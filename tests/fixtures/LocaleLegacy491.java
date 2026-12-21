import java.util.Locale;

public class LocaleLegacy491 {
    private static void show(String label, Locale locale) {
        System.out.println(label + "|" + locale.toLanguageTag() + "|" + locale + "|"
                + locale.getLanguage() + "|" + locale.getScript() + "|" + locale.getCountry()
                + "|" + locale.getVariant() + "|" + locale.getExtension('x') + "|"
                + locale.getUnicodeLocaleType("ca") + "|" + locale.getUnicodeLocaleType("nu")
                + "|" + locale.hashCode());
    }

    private static void copy(String label, Locale locale) {
        try {
            show(label, new Locale.Builder().setLocale(locale).build());
        } catch (RuntimeException error) {
            System.out.println(label + "|" + error);
        }
    }

    @SuppressWarnings("deprecation")
    public static void main(String[] args) {
        String[][] old = {{"ja", "JP", "JP"}, {"th", "TH", "TH"}, {"no", "NO", "NY"},
                {"ja", "JP", "jp"}, {"ja", "JP", "POSIX"}};
        for (String[] parts : old) {
            String label = String.join("/", parts);
            Locale made = new Locale(parts[0], parts[1], parts[2]);
            show("ctor3:" + label, made);
            copy("copy-ctor3:" + label, made);
            show("of3:" + label, Locale.of(parts[0], parts[1], parts[2]));
        }
        for (String language : new String[] {"iw", "ji", "in", "und", ""}) {
            show("ctor1:" + language, new Locale(language));
            show("ctor2:" + language, new Locale(language, "US"));
            show("of1:" + language, Locale.of(language));
            show("of2:" + language, Locale.of(language, "US"));
        }
        for (String tag : new String[] {"ja-JP-x-lvariant-JP", "ja-Latn-JP-x-lvariant-JP",
                "ja-JP-x-abc-lvariant-JP", "ja-JP-u-ca-iso8601-x-lvariant-JP",
                "th-TH-x-lvariant-TH", "th-Latn-TH-x-lvariant-TH",
                "th-TH-x-abc-lvariant-TH", "th-TH-u-nu-latn-x-lvariant-TH",
                "no-NO-x-lvariant-NY", "no-Latn-NO-x-lvariant-NY",
                "no-NO-x-abc-lvariant-NY", "no-NO-u-ca-foo-x-lvariant-NY",
                "ja-JP-x-lvariant-jp", "und", "und-US", "x-abc", "und-x-abc",
                "iw-IL", "ji-001", "in-ID"}) {
            Locale lenient = Locale.forLanguageTag(tag);
            show("tag:" + tag, lenient);
            show("strip-tag:" + tag, lenient.stripExtensions());
            copy("copy-tag:" + tag, lenient);
            show("strict:" + tag, new Locale.Builder().setLanguageTag(tag).build());
        }
        for (String tag : ("art-lojban cel-gaulish en-GB-oed i-ami i-bnn i-default "
                + "i-enochian i-hak i-klingon i-lux i-mingo i-navajo i-pwn i-tao i-tay "
                + "i-tsu no-bok no-nyn sgn-BE-FR sgn-BE-NL sgn-CH-DE zh-guoyu "
                + "zh-hakka zh-min zh-min-nan zh-xiang").split(" ")) {
            show("grand-tag:" + tag, Locale.forLanguageTag(tag));
            show("grand-strict:" + tag, new Locale.Builder().setLanguageTag(tag).build());
        }
        for (String tag : new String[] {"I-KLINGON", "CEL-GAULISH", "SGN-be-fr"}) {
            show("case-tag:" + tag, Locale.forLanguageTag(tag));
            show("case-strict:" + tag, new Locale.Builder().setLanguageTag(tag).build());
        }
        for (String[] parts : new String[][] {{"ja-JP", "JP"}, {"th-TH", "TH"},
                {"no-NO", "NY"}, {"ja-Latn-JP", "JP"}, {"th-Latn-TH", "TH"},
                {"no-Latn-NO", "NY"}}) {
            Locale.Builder builder = new Locale.Builder().setLanguageTag(parts[0]);
            builder.setExtension('x', "lvariant-" + parts[1]);
            show("extension:" + parts[0], builder.build());
            copy("copy-extension:" + parts[0], builder.build());
        }
        for (String[] parts : new String[][] {{"ja-JP", "JP", "ca", "iso8601"},
                {"th-TH", "TH", "nu", "latn"}}) {
            Locale.Builder builder = new Locale.Builder().setLanguageTag(parts[0]);
            builder.setExtension('u', parts[2] + "-" + parts[3]);
            builder.setExtension('x', "lvariant-" + parts[1]);
            show("explicit:" + parts[0], builder.build());
            copy("copy-explicit:" + parts[0], builder.build());
        }
        Locale.Builder remainder = new Locale.Builder().setLanguageTag("ja-JP");
        remainder.setExtension('x', "abc-lvariant-JP");
        show("remainder", remainder.build());
        copy("copy-remainder", remainder.build());
    }
}
