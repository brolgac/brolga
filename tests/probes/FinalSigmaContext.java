import java.util.Locale;

/// How the JVM's root-locale toLowerCase treats the code points around a capital sigma, read
/// from whether the sigma becomes final (U+03C2) or not (U+03C3).
///
/// Part 1 prints, for every code point c (surrogates as lone units), its class looking backward
/// and looking forward, as maximal ranges with the same pair:
///   backward: cased if c "Σ" ends final, ignorable if only "A" c "Σ" does, else other;
///   forward:  cased if "AΣ" c does not end final, ignorable if "AΣ" c "a" does not, else other.
/// "A" c "Σ" puts c at index 1 and c "Σ" puts it at index 0.
///
/// Part 2 prints the strings of issue 204 unit by unit.
///
/// Part 3 checks this rule on every supplementary code point c, in eight contexts: "letter" is a
/// general category of Lu, Ll or Lt.
///   - Backward, c is never skipped. Starting at index 0 it counts as cased when it is a letter.
///     Starting anywhere else it counts as not cased.
///   - Forward, c is never skipped, and counts as cased when it is a letter.
///
/// Run: java tests/probes/FinalSigmaContext.java
public class FinalSigmaContext {
    static boolean fin(String s) {
        String l = s.toLowerCase(Locale.ROOT);
        if (l.indexOf('ς') >= 0) return true;
        if (l.indexOf('σ') < 0) throw new AssertionError("no sigma in " + s);
        return false;
    }

    static String text(int c) {
        return c >= 0xD800 && c <= 0xDFFF ? String.valueOf((char) c) : new String(Character.toChars(c));
    }

    static String classify(int c) {
        String u = text(c);
        boolean b1 = fin("A" + u + "Σ");
        boolean b2 = fin(u + "Σ");
        boolean a1 = fin("AΣ" + u);
        boolean a2 = fin("AΣ" + u + "a");
        String back = b2 ? "cased" : b1 ? "ignorable" : "other";
        String fwd = !a1 ? "cased" : !a2 ? "ignorable" : "other";
        return back + " " + fwd;
    }

    static String units(String s) {
        StringBuilder b = new StringBuilder();
        for (char ch : s.toCharArray()) {
            b.append(String.format("%04X ", (int) ch));
        }
        return b.toString().trim();
    }

    public static void main(String[] args) {
        System.out.println("java.version " + System.getProperty("java.version"));
        int start = 0;
        String cur = classify(0);
        for (int c = 1; c <= 0x110000; c++) {
            String k = c <= 0x10FFFF ? classify(c) : null;
            if (!cur.equals(k)) {
                System.out.printf("%04X..%04X %s%n", start, c - 1, cur);
                start = c;
                cur = k;
            }
        }

        String[] cases = {
            "A𐨏Σ", "A𞀀Σ", "ÁΣ", "𐐀Σ",
            "x𐐀Σ", "𐐀́Σ", "a𐐀́Σ",
            "AΣ𐨏a", "AΣ𐐨", "AΣ́𐐨",
        };
        for (String s : cases) {
            System.out.println("case " + units(s) + " -> " + units(s.toLowerCase(Locale.ROOT)));
        }

        int checked = 0;
        int mismatches = 0;
        for (int c = 0x10000; c <= 0x10FFFF; c++) {
            int type = Character.getType(c);
            boolean letter = type == Character.UPPERCASE_LETTER || type == Character.LOWERCASE_LETTER
                    || type == Character.TITLECASE_LETTER;
            String u = text(c);
            // Each context, and whether the rule says its sigma is final.
            Object[][] contexts = {
                {u + "Σ", letter},
                {u + "́Σ", letter},
                {"A" + u + "Σ", false},
                {"́" + u + "Σ", false},
                {"AB" + u + "́Σ", false},
                {"AΣ" + u, !letter},
                {"AΣ" + u + "a", !letter},
                {"AΣ́" + u + "a", !letter},
            };
            for (Object[] context : contexts) {
                checked++;
                if (fin((String) context[0]) != (Boolean) context[1]) {
                    mismatches++;
                    System.out.println("mismatch " + units((String) context[0]));
                }
            }
        }
        System.out.println("supplementary rule: " + checked + " strings checked, " + mismatches + " mismatches");
    }
}
