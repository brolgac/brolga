package app;

import java.io.StringReader;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.PropertyResourceBundle;
import java.util.ResourceBundle;
import java.util.TreeSet;

/**
 * ResourceBundle lookups over class path bundles: properties files in a directory and a jar,
 * and bundle classes. Every base name is a constant except the two read from blank finals, which
 * the compiler cannot see; their lines differ from the JVM's unless every resource is embedded.
 */
public class Bundles {
    /** A constant variable: javac writes its value at each use. */
    static final String FOLDED = "app.msg.Folded";

    /** Blank finals: each use reads the field. */
    static final String BLANK;
    static final String BLANK_CLASS;

    static {
        BLANK = "app.msg.Blank";
        BLANK_CLASS = "app.msg.BlankClass";
    }

    static String describe(ResourceBundle b) {
        String name = b.getClass().getName();
        if (name.startsWith("java.util.")) {
            name = name.substring("java.util.".length());
        }
        return name + " [" + b.getLocale() + "] base=" + b.getBaseBundleName() + " k="
                + (b.containsKey("k") ? b.getString("k") : "-");
    }

    static void missing(String label, MissingResourceException e) {
        System.out.println(label + " missing: " + e.getMessage() + " | class=" + e.getClassName()
                + " key=[" + e.getKey() + "]");
    }

    static void b(Locale l) {
        try {
            System.out.println("B " + l + " -> " + describe(ResourceBundle.getBundle("app.msg.B", l)));
        } catch (MissingResourceException e) {
            missing("B " + l, e);
        }
    }

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.GERMANY);
        b(Locale.CANADA_FRENCH);
        b(Locale.FRANCE);
        b(Locale.JAPAN);
        b(Locale.ROOT);
        b(Locale.ITALY);
        b(Locale.of("no", "NO", "NY"));
        b(Locale.of("nb"));
        b(Locale.of("nn", "NO"));
        b(Locale.of("en", "US", "POSIX"));
        b(Locale.of("en", "US"));

        System.out.println("words fr: " + describe(ResourceBundle.getBundle("lib.words", Locale.FRANCE)));
        // BEGIN replacement: ResourceBundle
        System.out.println("words de_AT: " + ResourceBundle.getBundle("lib.words", Locale.of("de", "AT")).getString("w"));
        // END replacement: ResourceBundle
        System.out.println("words ja: " + ResourceBundle.getBundle("lib.words", Locale.JAPAN).getString("w"));
        System.out.println("slash: " + describe(ResourceBundle.getBundle("app/msg/Slash", Locale.FRANCE)));
        System.out.println("plain: " + describe(ResourceBundle.getBundle("app.msg.Plain", Locale.FRANCE)));
        System.out.println("priv: " + describe(ResourceBundle.getBundle("app.msg.Priv", Locale.FRANCE)));
        System.out.println("abs: " + describe(ResourceBundle.getBundle("app.msg.Abs", Locale.FRANCE)));
        System.out.println("hid: " + describe(ResourceBundle.getBundle("app.msg.Hid", Locale.FRANCE)));
        System.out.println("only fr: " + describe(ResourceBundle.getBundle("app.msg.Only", Locale.FRANCE)));
        try {
            ResourceBundle.getBundle("app.msg.Nope", Locale.FRANCE);
        } catch (MissingResourceException e) {
            missing("nope", e);
        }
        try {
            ResourceBundle.getBundle("app.msg.Nope");
        } catch (MissingResourceException e) {
            missing("nope default", e);
        }

        // Constant names javac folds count; blank finals do not.
        System.out.println("folded: " + describe(ResourceBundle.getBundle(FOLDED)));
        System.out.println("joined: " + describe(ResourceBundle.getBundle("app.msg." + "Joined")));
        try {
            System.out.println("blank: " + describe(ResourceBundle.getBundle(BLANK)));
        } catch (MissingResourceException e) {
            System.out.println("blank: missing");
        }
        try {
            System.out.println("blank class: " + describe(ResourceBundle.getBundle(BLANK_CLASS)));
        } catch (MissingResourceException e) {
            System.out.println("blank class: missing");
        }

        Locale.setDefault(Locale.ROOT);
        b(Locale.JAPAN);
        Locale.setDefault(Locale.US);
        b(Locale.JAPAN);
        Locale.setDefault(Locale.GERMANY);

        ResourceBundle fc = ResourceBundle.getBundle("app.msg.B", Locale.CANADA_FRENCH);
        System.out.println("fr_CA only_root=" + fc.getString("only_root") + " keys="
                + sorted(Collections.list(fc.getKeys())) + " keySet=" + sorted(fc.keySet()));
        try {
            fc.getString("absent");
        } catch (MissingResourceException e) {
            missing("absent", e);
        }
        System.out.println("same instance=" + (fc == ResourceBundle.getBundle("app.msg.B", Locale.CANADA_FRENCH)));
        ResourceBundle.clearCache();
        System.out.println("after clearCache same=" + (fc == ResourceBundle.getBundle("app.msg.B", Locale.CANADA_FRENCH)));

        System.out.println("many props=" + sorted(Collections.list(ResourceBundle.getBundle("app.msg.Many").getKeys())));
        System.out.println("many list=" + sorted(Collections.list(ResourceBundle.getBundle("app.msg.ManyList").getKeys())));
        System.out.println("many keySet=" + sorted(ResourceBundle.getBundle("app.msg.Many").keySet()));
        ResourceBundle utf = ResourceBundle.getBundle("app.msg.Utf");
        ResourceBundle latin = ResourceBundle.getBundle("app.msg.Latin");
        ResourceBundle esc = ResourceBundle.getBundle("app.msg.Escapes");
        System.out.println("utf=" + codes(utf.getString("u")) + " latin=" + codes(latin.getString("u"))
                + " escapes=" + codes(esc.getString("u")) + " multi=" + esc.getString("multi"));

        ResourceBundle arr = ResourceBundle.getBundle("app.msg.Arr");
        System.out.println("array=" + String.join(",", arr.getStringArray("list")) + " object=" + arr.getObject("n"));
        try {
            arr.getString("n");
        } catch (ClassCastException e) {
            System.out.println("getString of Integer: " + e.getMessage());
        }
        try {
            ResourceBundle.getBundle(null);
        } catch (NullPointerException e) {
            System.out.println("null name NPE");
        }
        try {
            ResourceBundle.getBundle("app.msg.B", (Locale) null);
        } catch (NullPointerException e) {
            System.out.println("null locale NPE");
        }
        try {
            ResourceBundle.getBundle("app.msg.B", Locale.ROOT, (ClassLoader) null);
        } catch (NullPointerException e) {
            System.out.println("null loader NPE");
        }
        try {
            fc.getObject(null);
        } catch (NullPointerException e) {
            System.out.println("null key NPE");
        }
        System.out.println("with loader: " + describe(ResourceBundle.getBundle("app.msg.B", Locale.FRANCE,
                Bundles.class.getClassLoader())));

        ResourceBundle odd = ResourceBundle.getBundle("app.msg.Odd");
        System.out.println("odd containsKey hidden=" + odd.containsKey("hidden") + " ghost="
                + odd.containsKey("ghost") + " shown=" + odd.containsKey("shown") + " keySet="
                + sorted(odd.keySet()) + " locale=[" + odd.getLocale() + "]");
        PropertyResourceBundle direct = new PropertyResourceBundle(new StringReader("a=1\nb=2"));
        System.out.println("direct locale=" + direct.getLocale() + " base=" + direct.getBaseBundleName()
                + " keys=" + sorted(Collections.list(direct.getKeys())));

        control();
    }

    /** Key order is not promised (decision 0068), so keys print sorted. */
    static TreeSet<String> sorted(Collection<String> keys) {
        return new TreeSet<>(keys);
    }

    static String codes(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            sb.append(c < 128 ? String.valueOf(c) : "\\u" + Integer.toHexString(c));
        }
        return sb.toString();
    }

    static void control() throws Exception {
        ResourceBundle.Control c = ResourceBundle.Control.getControl(ResourceBundle.Control.FORMAT_DEFAULT);
        String[] tags = {"fr-CA", "en-US", "nb-NO", "no", "no-NO", "nb", "nn", "nn-NO", "ja"};
        for (String t : tags) {
            Locale l = Locale.forLanguageTag(t);
            System.out.println(t + " candidates=" + c.getCandidateLocales("app.msg.B", l));
        }
        for (Locale l : new Locale[] {Locale.of("en", "US", "A_B_C"), Locale.of("", "JP"),
                Locale.of("ja", "", "XX"), Locale.of("", "JP", "V"), Locale.of("no", "NO", "NY"), Locale.ROOT}) {
            System.out.println("[" + l + "] candidates=" + c.getCandidateLocales("app.msg.B", l)
                    + " bundle=" + c.toBundleName("app.msg.B", l));
        }
        System.out.println("toResourceName=" + c.toResourceName("a.b/C_fr", "properties"));
        System.out.println("fallback same=" + c.getFallbackLocale("x", Locale.GERMANY) + " other="
                + c.getFallbackLocale("x", Locale.FRANCE));
        ResourceBundle.Control nf = ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_DEFAULT);
        System.out.println("no fallback=" + nf.getFallbackLocale("x", Locale.FRANCE) + " formats="
                + nf.getFormats("x") + " " + ResourceBundle.Control.FORMAT_PROPERTIES + " "
                + ResourceBundle.Control.FORMAT_CLASS);
        System.out.println("control identity=" + (c == ResourceBundle.Control.getControl(List.of("java.class", "java.properties")))
                + " " + (nf == ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_DEFAULT)));
        try {
            ResourceBundle.Control.getControl(List.of("java.properties", "java.class"));
        } catch (IllegalArgumentException e) {
            System.out.println("bad formats: " + e.getMessage());
        }
        System.out.println("ttl=" + c.getTimeToLive("x", Locale.FRANCE) + " " + ResourceBundle.Control.TTL_DONT_CACHE
                + " " + ResourceBundle.Control.TTL_NO_EXPIRATION_CONTROL);
        try {
            c.newBundle("app.msg.B", Locale.ROOT, "java.text", Bundles.class.getClassLoader(), false);
        } catch (IllegalArgumentException e) {
            System.out.println("bad format: " + e.getMessage());
        }
        ResourceBundle made = c.newBundle("app.msg.B", Locale.GERMAN, "java.properties", Bundles.class.getClassLoader(), false);
        System.out.println("newBundle: locale=" + made.getLocale() + " base=" + made.getBaseBundleName() + " k=" + made.getString("k"));
        System.out.println("newBundle missing=" + c.newBundle("app.msg.B", Locale.CHINESE, "java.properties",
                Bundles.class.getClassLoader(), false));
        System.out.println("no fallback getBundle: " + describe(ResourceBundle.getBundle("app.msg.B", Locale.JAPAN, nf)));
        ResourceBundle.Control props = ResourceBundle.Control.getControl(ResourceBundle.Control.FORMAT_PROPERTIES);
        ResourceBundle.clearCache();
        System.out.println("properties only: " + describe(ResourceBundle.getBundle("app.msg.B", Locale.ITALY, props)));
        ResourceBundle.clearCache();
        ResourceBundle.Control custom = new ResourceBundle.Control() {
            @Override
            public List<Locale> getCandidateLocales(String base, Locale l) {
                return List.of(Locale.FRENCH, Locale.ROOT);
            }

            @Override
            public Locale getFallbackLocale(String base, Locale l) {
                return null;
            }
        };
        System.out.println("custom: " + describe(ResourceBundle.getBundle("app.msg.B", Locale.JAPAN, custom)));
        ResourceBundle.clearCache();
        System.out.println("custom default locale: " + describe(ResourceBundle.getBundle("app.msg.B", custom)));
        System.out.println("custom with loader: " + describe(ResourceBundle.getBundle("app.msg.B", Locale.KOREA,
                Bundles.class.getClassLoader(), custom)));
        System.out.println("control form class: " + describe(ResourceBundle.getBundle("app.msg.B", Locale.CANADA_FRENCH,
                ResourceBundle.Control.getControl(ResourceBundle.Control.FORMAT_DEFAULT))));
    }
}
