import java.util.Locale;

public class LocaleLegacyMutations491 {
    private static String view(Locale locale) {
        return locale.toLanguageTag() + "|" + locale + "|" + locale.getVariant() + "|"
                + locale.getExtension('x') + "|" + locale.getExtension('u') + "|"
                + locale.getUnicodeLocaleType("ca") + "|" + locale.hashCode();
    }

    private static void row(String label, Locale locale) {
        System.out.println(label + " => " + view(locale) + "|" + locale.getUnicodeLocaleType("nu"));
    }

    private static String copied(Locale locale) {
        try {
            Locale.Builder builder = new Locale.Builder().setLocale(locale);
            Locale copy = builder.build();
            return copy.equals(locale) + ":" + view(copy) + ":"
                    + builder.clearExtensions().build().toLanguageTag();
        } catch (RuntimeException error) {
            return error.toString();
        }
    }

    private static void outside(String tag) {
        Locale lenient = Locale.forLanguageTag(tag);
        String strict;
        try {
            Locale.Builder builder = new Locale.Builder().setLanguageTag(tag);
            Locale parsed = builder.build();
            strict = view(parsed) + ":" + lenient.equals(parsed) + ":" + copied(parsed)
                    + ":" + builder.clearExtensions().build().toLanguageTag();
        } catch (RuntimeException error) {
            strict = error.toString();
        }
        System.out.println("outside " + tag + " => " + view(lenient) + " / "
                + copied(lenient) + " / " + strict);
    }

    private static void copy(String label, Locale locale, String variant) {
        Locale.Builder builder = new Locale.Builder()
                .setLanguageTag("es-Latn-ES-POSIX-u-kk-foo-z-hi-x-old-lvariant-1996");
        try {
            builder.setLocale(locale);
            row(label + " copy", builder.build());
        } catch (RuntimeException error) {
            System.out.println(label + " copy => " + error);
        }
        row(label + " after", builder.setUnicodeLocaleKeyword("co", "phonebk")
                .setExtension('X', "lvariant-" + variant).build());
        row(label + " cleared", builder.clearExtensions().build());
    }

    private static void mutations(String tag, Locale.Builder builder) {
        row(tag + " initial", builder.build());
        row(tag + " co", builder.setUnicodeLocaleKeyword("co", "phonebk").build());
        row(tag + " remove", builder.setUnicodeLocaleKeyword("co", null).build());
        row(tag + " script", builder.setScript("Cyrl").build());
        row(tag + " region", builder.setScript("").setRegion("CA").build());
        row(tag + " dropX", builder.setExtension('x', null).build());
        row(tag + " clear", builder.clearExtensions().build());
    }

    public static void main(String[] args) {
        for (String[] old : new String[][] {{"JA", "jp", "JP", "Jpan"},
                {"TH", "th", "TH", "Thai"}, {"NO", "no", "NY", "Latn"}}) {
            String variant = old[2];
            for (String written : new String[] {variant, variant.toLowerCase(Locale.ROOT),
                    variant.substring(0, 1) + variant.substring(1).toLowerCase(Locale.ROOT)}) {
                copy(old[0] + " of " + written, Locale.of(old[0], old[1], written), variant);
                for (String script : new String[] {"", "-" + old[3]}) {
                    for (String extension : new String[] {"", "-u-co-phonebk",
                            "-u-abc-CA-iso8601-nu-latn", "-z-xyz", "-u-ca-japanese",
                            "-u-nu-thai", "-u-kn"}) {
                        String base = old[0] + script + "-" + old[1] + extension;
                        String tag = base + "-X-LvArIaNt-" + written;
                        Locale parsed = Locale.forLanguageTag(tag);
                        row(tag + " lenient", parsed);
                        copy(tag, parsed, variant);
                        copy(tag + " stripped", parsed.stripExtensions(), variant);
                        try {
                            mutations(tag + " strict", new Locale.Builder().setLanguageTag(tag));
                        } catch (RuntimeException error) {
                            for (String operation : new String[] {"initial", "co", "remove",
                                    "script", "region", "dropX", "clear"}) {
                                System.out.println(tag + " strict " + operation + " => " + error);
                            }
                        }
                        mutations(tag + " direct", new Locale.Builder().setLanguageTag(base)
                                .setExtension('x', "LVARIANT_" + written));
                    }
                }
            }
        }
        for (String tag : new String[] {"i-Klingon", "zh-haKKa", "no-boK",
                "I-KLINGON", "İ-klingon", "i-klingon-x-hi", "ja-JP-x-lvariant-JP-",
                "th-TH-x-lvariant-TH-!", "no-NO-x-lvariant-NY-", "JA-jp-x-lvariant-JP",
                "ja-JP-x-lvariant-jP", "th-TH-x-lvariant-Th"}) {
            outside(tag);
        }
        for (String tag : new String[] {"ja-JP-x-lvariant-JP", "th-TH-x-lvariant-TH",
                "no-NO-x-lvariant-NY", "ja-JP-u-ca-japanese-x-lvariant-JP",
                "th-TH-u-nu-thai-x-lvariant-TH"}) {
            try {
                System.out.println(tag + " => " + new Locale.Builder().setLanguageTag(tag)
                        .setExtension('x', null).build().toLanguageTag());
            } catch (RuntimeException error) {
                System.out.println(tag + " => " + error);
            }
        }
    }
}
