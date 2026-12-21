import java.nio.charset.Charset;
import java.util.Locale;

/**
 * Case mapping under the Turkish, Azeri and Lithuanian rules, through the no-argument forms
 * (which follow the default locale) and the Locale forms. Nothing here formats for the default
 * locale, so the program runs under every environment the test chooses.
 */
public class LocaleCaseMapping {
    static String escape(String s) {
        StringBuilder out = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c >= 32 && c < 127) {
                out.append(c);
            } else {
                String hex = Integer.toHexString(c).toUpperCase(Locale.ROOT);
                out.append("\\u").append("0000".substring(hex.length())).append(hex);
            }
        }
        return out.toString();
    }

    static long mix(long hash, String s) {
        for (int i = 0; i < s.length(); i++) {
            hash = (hash ^ s.charAt(i)) * 0x100000001b3L;
        }
        return (hash ^ 0xFFFF) * 0x100000001b3L;
    }

    /** The mapping a locale selects, or the default's when {@code locale} is null. */
    static String lower(String s, Locale locale) {
        return locale == null ? s.toLowerCase() : s.toLowerCase(locale);
    }

    static String upper(String s, Locale locale) {
        return locale == null ? s.toUpperCase() : s.toUpperCase(locale);
    }

    static String name(Locale locale) {
        return locale == null ? "default" : locale.toLanguageTag();
    }

    /**
     * Capital sigma is lower-cased by Unicode's Final_Sigma rule here, while the JVM applies
     * Unicode 4.0's Final_Cased condition (JDK-8133167): the status page lists the difference, and
     * the probe tests/status/FinalSigma.java shows it. On strings of this alphabet the two rules
     * disagree only where U+10A0F, a supplementary mark the JVM does not skip, comes just before
     * the sigma, so {@link #exhaustive} leaves those strings out. The samples keep only strings on
     * which the two rules agree.
     */
    static final int[] ALPHABET = {
        'I', 'i', 'J', 0x12E, 0x130, 0x307, 0x300, 0x323, 0xCC, 0x10A0F, 'a', 0x1D165, 0x3A3,
    };

    static void sample(String text, Locale locale) {
        System.out.println("[N] " + name(locale) + " " + escape(text) + " | up " + escape(upper(text, locale))
                + " lo " + escape(lower(text, locale)));
    }

    static void samples(Locale locale) {
        String[] texts = {
            "title", "TITLE", "I\u0130 \u0131i", "I\u0307", "I\u0323\u0307", "I\u0300\u0307", "\u0130\u0307",
            "\u00CC\u00CD\u0128", "i\u0307", "j\u0323\u0307", "i\u0300\u0307", "I\u0323\u0300\u0307", "i\u0323\u0323\u0307", "I\u0323\u0323\u0300", "\u012F\u0307", "\u0456\u0307",
            "\u03A3 A\u03A3 \u0391\u03A3.",
            "\uD801\uDC00\u03A3", "\uD835\uDC00\u03A3", "A\u03A3\uD801\uDC28",
            "\uD801\uDC00\u0301\u03A3", "\uD835\uDC00\u03A3\u03A3", "\uD802\uDE0FA\u03A3\u0301\uD801\uDC28",
            "\u00DF\u01C5\uFB03", "I\uD834\uDD65\u0307", "i\uD838\uDC00\u0307",
            "",
        };
        for (String text : texts) {
            sample(text, locale);
        }
    }

    /**
     * Every string of up to {@code maxLength} characters over the alphabet, hashed per length, but
     * those where the JVM and Unicode's Final_Sigma rule disagree (see {@link #ALPHABET}).
     */
    static void exhaustive(Locale locale, int maxLength) {
        int n = ALPHABET.length;
        int[] index = new int[4];
        for (int length = 1; length <= maxLength; length++) {
            long up = 0xcbf29ce484222325L;
            long lo = 0xcbf29ce484222325L;
            long count = 1;
            for (int i = 0; i < length; i++) {
                count *= n;
            }
            for (long k = 0; k < count; k++) {
                long rest = k;
                StringBuilder s = new StringBuilder();
                for (int i = 0; i < length; i++) {
                    s.appendCodePoint(ALPHABET[(int) (rest % n)]);
                    rest /= n;
                }
                String text = s.toString();
                if (text.contains("\uD802\uDE0F\u03A3")) {
                    continue;
                }
                up = mix(up, upper(text, locale));
                lo = mix(lo, lower(text, locale));
            }
            System.out.println("[N] exhaustive " + name(locale) + " " + length + " | up " + Long.toHexString(up)
                    + " lo " + Long.toHexString(lo));
        }
    }

    /**
     * Each code point alone, then between a letter and a combining dot, so the combining classes
     * and the soft-dotted letters the rules look at are all tried.
     */
    static void sweep(Locale locale) {
        long up = 0xcbf29ce484222325L;
        long lo = 0xcbf29ce484222325L;
        String[] frames = {"I%s\u0307", "i%s\u0307", "I%s\u0300"};
        for (int cp = 0; cp < 0x20000; cp++) {
            // The JVM drops a dot after these two subscript and superscript i letters in contexts the
            // Unicode rules do not describe, so they are left out.
            if (cp >= 0xD800 && cp < 0xE000 || cp == 0x1D62 || cp == 0x2071) {
                continue;
            }
            // Only marks have a combining class, so the other code points are thinned out.
            int type = Character.getType(cp);
            boolean mark = type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK
                    || type == Character.COMBINING_SPACING_MARK;
            if (!mark && cp >= 0x250 && cp % 61 != 0 && "\u0268\u0456\u0458\u1E2D\u1ECB".indexOf(cp) < 0) {
                continue;
            }
            String c = new String(Character.toChars(cp));
            for (String frame : frames) {
                int at = frame.indexOf("%s");
                String text = frame.substring(0, at) + c + frame.substring(at + 2);
                up = mix(up, upper(text, locale));
                lo = mix(lo, lower(text, locale));
            }
        }
        System.out.println("[N] sweep " + name(locale) + " | up " + Long.toHexString(up) + " lo " + Long.toHexString(lo));
    }

    /** Library code that normalises names must not follow the default locale. */
    static void library() {
        System.out.println("[N] locale names | " + Locale.of("ID", "tr") + " " + Locale.of("TR", "id")
                + " " + Locale.forLanguageTag("ID-tr-Latn") + " " + Locale.of("lt", "LT").hashCode());
        System.out.println("[N] charsets | " + Charset.forName("iso-8859-1").name() + " " + Charset.forName("UTF-8").name()
                + " " + Charset.forName("ISO-8859-1").name() + " " + Charset.isSupported("ISO-8859-1"));
        System.out.println("[N] formatted | " + String.format(Locale.ROOT, "%E %G %X %A %B %S", Double.POSITIVE_INFINITY,
                Double.POSITIVE_INFINITY, 255, 1.5, true, "title"));
    }

    public static void main(String[] args) {
        Locale[] locales = {
            null, Locale.ROOT, Locale.ENGLISH, Locale.forLanguageTag("tr"), Locale.forLanguageTag("TR-tr"),
            Locale.forLanguageTag("az"), Locale.forLanguageTag("az-Cyrl"), Locale.forLanguageTag("lt"),
            Locale.of("tur"), Locale.of("lt", "LT", "x"),
        };
        for (Locale locale : locales) {
            samples(locale);
        }
        for (Locale locale : locales) {
            boolean ruled = locale == null || !locale.getLanguage().isEmpty() && locale.getCountry().isEmpty();
            exhaustive(locale, ruled ? 3 : 2);
        }
        for (Locale locale : new Locale[] {Locale.forLanguageTag("tr"), Locale.forLanguageTag("lt")}) {
            sweep(locale);
        }
        library();

        // The no-argument forms read the default each time it changes.
        Locale first = Locale.getDefault();
        for (String tag : new String[] {"tr", "lt", "en", "az", "", "tr"}) {
            Locale.setDefault(Locale.forLanguageTag(tag));
            samples(null);
            exhaustive(null, 3);
            library();
        }
        // The category defaults do not change what the no-argument forms read.
        Locale.setDefault(Locale.forLanguageTag("lt"));
        Locale.setDefault(Locale.Category.DISPLAY, Locale.forLanguageTag("tr"));
        Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("tr"));
        sample("title I\u0130", null);
        Locale.setDefault(Locale.ROOT);
        Locale.setDefault(Locale.Category.DISPLAY, Locale.forLanguageTag("tr"));
        sample("title I\u0130", null);
        Locale.setDefault(first);
        sample("title I\u0130", null);
    }
}
