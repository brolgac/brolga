import java.util.Locale;

/**
 * Whether a capital sigma lower-cases to the final form (U+03C2) or not (U+03C3) next to the
 * characters where Unicode's Final_Sigma rule and the JVM disagree. The library follows Unicode:
 * a cased letter before the sigma and none after it, skipping case-ignorable characters
 * (Case_Ignorable and Cased, for every code point). The JVM applies Unicode 4.0's Final_Cased
 * condition instead (JDK-8133167), so the two differ beside digits, quotes, hyphens and many
 * other BMP characters, and beside every supplementary mark and most supplementary letters.
 *
 * The first lines are single strings. Then every assigned supplementary code point is tried in
 * ten contexts, before and after the sigma, at the start of the string and after other text, and
 * with a combining mark between; each context prints how many sigmas became final and a hash of
 * which ones did.
 */
public class FinalSigma {
    static String units(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            b.append(String.format("%04X ", (int) c));
        }
        return b.toString().trim();
    }

    public static void main(String[] args) {
        String[] texts = {
            // BMP code points.
            "A0Σ", "A\"Σ", "AΣ0a", "A㐀Σ", "A一Σ", "AΣ:B", "A:Σ", "ªΣ", "AⒶΣ", "ʰΣ",
            // Supplementary code points, and lone surrogates.
            "𐐀Σ", "x𐐀Σ", "A𐨏Σ", "A𞀀Σ", "𐐀\u0301Σ", "a𐐀\u0301Σ",
            "AΣ𐨏a", "AΣ𐐨", "AΣ\u0301𐐨", "A\uD801Σ", "A\uDC00Σ", "AΣ\uDC00a",
            "\uD801𐐀Σ", "\uDC00𐐀Σ", "𝐀\u0301\u0301Σ",
        };
        for (String text : texts) {
            System.out.println(units(text) + " -> " + units(text.toLowerCase(Locale.ROOT)));
        }
        String[] contexts = {
            "%sΣ", "%s\u0301Σ", "A%sΣ", "\u0301%sΣ", "AB%s\u0301Σ", "x%s\u0301ΣΣ",
            "AΣ%s", "AΣ%sa", "AΣ\u0301%sa", "%sΣ%s",
        };
        for (String context : contexts) {
            int at = context.indexOf("%s");
            String head = context.substring(0, at);
            String tail = context.substring(at + 2);
            long hash = 0xcbf29ce484222325L;
            int finals = 0;
            int tried = 0;
            for (int cp = 0x10000; cp <= 0x10FFFF; cp++) {
                int type = Character.getType(cp);
                if (type == Character.UNASSIGNED || type == Character.PRIVATE_USE) {
                    continue;
                }
                String c = new String(Character.toChars(cp));
                String text = head + c + tail.replace("%s", c);
                String lower = text.toLowerCase(Locale.ROOT);
                tried++;
                for (int i = 0; i < lower.length(); i++) {
                    if (lower.charAt(i) == 'ς') {
                        finals++;
                        hash = (hash ^ cp ^ ((long) i << 32)) * 0x100000001b3L;
                    }
                }
            }
            System.out.println(units(context) + " | tried " + tried + " final " + finals + " hash " + Long.toHexString(hash));
        }
    }
}
