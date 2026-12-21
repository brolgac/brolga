import java.util.Locale;

public class BuilderState {
    static void show(Exception e) {
        System.out.println(e instanceof NullPointerException ? e.getClass().getName() : e);
    }

    interface Call { String run(); }

    static void probe(String label, Call call) {
        try {
            System.out.println(label + " " + call.run());
        } catch (Exception e) {
            System.out.println(label + " " + e);
        }
    }

    public static void main(String[] args) {
        var withExtensions = Locale.forLanguageTag("en-k-abc-i-xyz-u-ca-buddhist");
        for (char key : new char[]{'\u212a', '\u0130', '\u017f', '\uff4b', '\u0131', '\u0660'}) {
            String label = Integer.toHexString(key);
            probe("set " + label, () -> new Locale.Builder().setLanguage("en")
                    .setExtension(key, "abc").build().toLanguageTag());
            probe("null " + label, () -> new Locale.Builder().setLanguage("en")
                    .setExtension(key, null).build().toLanguageTag());
            probe("get " + label, () -> withExtensions.getExtension(key));
            probe("tag " + label, () -> Locale.forLanguageTag("en-" + key + "-abc").toLanguageTag());
            probe("strict " + label, () -> new Locale.Builder()
                    .setLanguageTag("en-" + key + "-abc").build().toLanguageTag());
            probe("keyword " + label, () -> new Locale.Builder()
                    .setUnicodeLocaleKeyword("c" + key, "abc").build().toLanguageTag());
            probe("keyword type " + label, () -> new Locale.Builder()
                    .setUnicodeLocaleKeyword("ca", "ab" + key).build().toLanguageTag());
            probe("locale type " + label, () -> withExtensions.getUnicodeLocaleType("c" + key));
        }
        probe("get K", () -> withExtensions.getExtension('K'));
        probe("get U", () -> withExtensions.getExtension('U'));
        var b = new Locale.Builder().setLanguage("en");
        for (String s : new String[]{"abc", "ABC", "ab", "abcdefgh", "abcdefghi", null, "foo"}) {
            try { b.addUnicodeLocaleAttribute(s); } catch (Exception e) { show(e); }
            System.out.println(b.build().toLanguageTag());
            try { b.removeUnicodeLocaleAttribute(s); } catch (Exception e) { show(e); }
            System.out.println(b.build().toLanguageTag());
        }
        for (String s : new String[]{"gregory","foo_bar","foo-b","",null,"buddhist"}) {
            try { b.setUnicodeLocaleKeyword("CA", s); } catch (Exception e) { show(e); }
            var l = b.build();
            System.out.println(l.toLanguageTag()+" "+l.getUnicodeLocaleType("ca"));
        }
        for (int key = 0; key < 128; key++) {
            for (String value : new String[]{null, "", "abc"}) {
                try {
                    var locale = new Locale.Builder().setLanguage("en")
                            .setExtension((char) key, value).build();
                    System.out.println("ascii " + key + " " + value + " " + locale.toLanguageTag());
                } catch (Exception e) {
                    System.out.println("ascii " + key + " " + value + " " + e);
                }
            }
        }
        for (String key : new String[]{"ca", "c0", "0c", "00", "a!"}) {
            try {
                var locale = new Locale.Builder().setUnicodeLocaleKeyword(key, "foo").build();
                System.out.println("unicode key " + key + " " + locale.toLanguageTag()
                        + " " + locale.getUnicodeLocaleType(key));
            } catch (Exception e) {
                System.out.println("unicode key " + key + " " + e);
            }
        }
        for (String tag : new String[]{"en-0-abc-a-xyz", "en-0-abc", "en-a-xy", "en-a-x"}) {
            var lenient = Locale.forLanguageTag(tag);
            System.out.println("lenient " + tag + " " + lenient.toLanguageTag());
            System.out.println("setLocale " + tag + " "
                    + new Locale.Builder().setLocale(lenient).build().toLanguageTag());
            try {
                System.out.println("strict " + tag + " "
                        + new Locale.Builder().setLanguageTag(tag).build().toLanguageTag());
            } catch (Exception e) {
                System.out.println("strict " + tag + " " + e);
            }
        }
        try {
            System.out.println("digit get " + Locale.forLanguageTag("en").getExtension('0'));
        } catch (Exception e) {
            System.out.println("digit get " + e);
        }
        for (String type : new String[]{"foo_bar", "foo-bar", "foo__bar", "foo_b", "foo-bar_baz"}) {
            try {
                var locale = new Locale.Builder().setLanguage("en")
                        .setUnicodeLocaleKeyword("ca", type).build();
                var copy = new Locale.Builder().setLocale(locale).build();
                var parsed = Locale.forLanguageTag(locale.toLanguageTag());
                System.out.println("type " + type + " " + locale.toLanguageTag() + " "
                        + locale.getUnicodeLocaleType("ca") + " " + locale + " " + locale.hashCode());
                System.out.println("copy " + copy.toLanguageTag() + " " + copy.equals(locale)
                        + " " + copy.hashCode());
                System.out.println("parsed " + parsed.toLanguageTag() + " " + parsed.equals(locale));
            } catch (Exception e) {
                System.out.println("type " + type + " " + e);
            }
        }
        for (String attribute : new String[]{"foo_bar", "foo-bar"}) {
            try {
                System.out.println("attribute " + attribute + " " + new Locale.Builder()
                        .addUnicodeLocaleAttribute(attribute).build().toLanguageTag());
            } catch (Exception e) {
                System.out.println("attribute " + attribute + " " + e);
            }
        }
        for (char k : new char[]{'u','X','a','0','!'}) {
            for (String s : new String[]{"foo_bar","xy","x","ab--cd","a_b","abc",null}) {
                try { b.setExtension(k,s); } catch (Exception e) { show(e); }
                System.out.println(k+" "+s+" "+b.build().toLanguageTag());
            }
        }
    }
}
