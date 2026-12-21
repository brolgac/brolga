import java.util.Locale;

/**
 * Checks Character.Subset and Character.UnicodeBlock: every code point's block, char/int parity,
 * constant identity and equality, forName canonical/alias/locale/invalid cases, and exceptions.
 */
public class CharacterUnicodeBlock {
    static class CustomSubset extends Character.Subset {
        CustomSubset(String name) {
            super(name);
        }
    }

    public static void main(String[] args) {
        checkSubset();
        checkNamedConstants();
        checkAllCodePoints();
        checkInvalidCodePoints();
        checkForName();
    }

    static void checkSubset() {
        try {
            new CustomSubset(null);
            System.out.println("subset-null: unexpected success");
        } catch (Throwable t) {
            System.out.println("subset-null: " + t.getClass().getName() + ": " + t.getMessage());
        }
        CustomSubset a1 = new CustomSubset("alpha");
        CustomSubset a2 = new CustomSubset("alpha");
        CustomSubset empty = new CustomSubset("");
        System.out.println("subset-eq-self: " + a1.equals(a1));
        System.out.println("subset-eq-other: " + a1.equals(a2));
        System.out.println("subset-eq-null: " + a1.equals(null));
        System.out.println("subset-eq-str: " + a1.equals("alpha"));
        System.out.println("subset-hash: " + (a1.hashCode() == System.identityHashCode(a1)));
        System.out.println("subset-str: [" + a1 + "][" + empty + "]");
    }

    @SuppressWarnings("deprecation")
    static void checkNamedConstants() {
        // Every constant named in #418 plus representative Unicode 16.0 blocks and SURROGATES_AREA.
        checkPair(0x0041, Character.UnicodeBlock.BASIC_LATIN);
        checkPair(0x2E80, Character.UnicodeBlock.CJK_RADICALS_SUPPLEMENT);
        checkPair(0x3000, Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION);
        checkPair(0x3041, Character.UnicodeBlock.HIRAGANA);
        checkPair(0x30A1, Character.UnicodeBlock.KATAKANA);
        checkPair(0x3131, Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO);
        checkPair(0x31F0, Character.UnicodeBlock.KATAKANA_PHONETIC_EXTENSIONS);
        checkPair(0x3200, Character.UnicodeBlock.ENCLOSED_CJK_LETTERS_AND_MONTHS);
        checkPair(0x3400, Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A);
        checkPair(0x4E00, Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS);
        checkPair(0x1100, Character.UnicodeBlock.HANGUL_JAMO);
        checkPair(0xAC00, Character.UnicodeBlock.HANGUL_SYLLABLES);
        checkPair(0xD800, Character.UnicodeBlock.HIGH_SURROGATES);
        checkPair(0xDB80, Character.UnicodeBlock.HIGH_PRIVATE_USE_SURROGATES);
        checkPair(0xDC00, Character.UnicodeBlock.LOW_SURROGATES);
        checkPair(0xF900, Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS);
        checkPair(0xFE30, Character.UnicodeBlock.CJK_COMPATIBILITY_FORMS);
        checkPair(0xFF01, Character.UnicodeBlock.HALFWIDTH_AND_FULLWIDTH_FORMS);
        checkPair(0xFFF0, Character.UnicodeBlock.SPECIALS);
        checkPair(0x20000, Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B);
        // Unicode 16.0 additions
        checkPair(0x10D40, Character.UnicodeBlock.GARAY);
        checkPair(0x16100, Character.UnicodeBlock.GURUNG_KHEMA);
        checkPair(0x16D40, Character.UnicodeBlock.KIRAT_RAI);
        checkPair(0x1E5D0, Character.UnicodeBlock.OL_ONAL);
        checkPair(0x11BC0, Character.UnicodeBlock.SUNUWAR);
        checkPair(0x105C0, Character.UnicodeBlock.TODHRI);
        checkPair(0x11380, Character.UnicodeBlock.TULU_TIGALARI);
        checkPair(0x13460, Character.UnicodeBlock.EGYPTIAN_HIEROGLYPHS_EXTENDED_A);
        checkPair(0x1CC00, Character.UnicodeBlock.SYMBOLS_FOR_LEGACY_COMPUTING_SUPPLEMENT);

        // Surrogate boundaries and gaps
        int[] boundaries = {0x0000, 0x007F, 0x0080, 0x2FDF, 0x2FE0, 0xD7FF, 0xD800, 0xDB7F, 0xDB80, 0xDBFF,
            0xDC00, 0xDFFF, 0xE000, 0xFFFF, 0x10000, 0x10FFFF};
        for (int cp : boundaries) {
            System.out.println("cp-" + Integer.toHexString(cp) + ": " + Character.UnicodeBlock.of(cp));
        }

        // SURROGATES_AREA is a distinct constant never returned by of(int).
        Character.UnicodeBlock sa = Character.UnicodeBlock.SURROGATES_AREA;
        System.out.println("surrogates-area: " + sa + " eq-self=" + sa.equals(sa)
                + " eq-high=" + sa.equals(Character.UnicodeBlock.HIGH_SURROGATES)
                + " hash=" + (sa.hashCode() == System.identityHashCode(sa)));
    }

    static void checkPair(int cp, Character.UnicodeBlock expected) {
        Character.UnicodeBlock got = Character.UnicodeBlock.of(cp);
        boolean ok = got == expected && got.equals(expected)
                && (expected == Character.UnicodeBlock.BASIC_LATIN || !got.equals(Character.UnicodeBlock.BASIC_LATIN));
        if (cp <= 0xFFFF) {
            ok = ok && Character.UnicodeBlock.of((char) cp) == expected;
        }
        System.out.println("pair " + expected + ": " + ok);
    }

    @SuppressWarnings("deprecation")
    static void checkAllCodePoints() {
        long[] planeSums = new long[17];
        int charDiffs = 0;
        int nullCount = 0;
        int transitions = 0;
        int roundTripDiffs = 0;
        boolean sawSurrogatesArea = false;
        Character.UnicodeBlock prev = null;

        for (int cp = 0; cp <= Character.MAX_CODE_POINT; cp++) {
            Character.UnicodeBlock b = Character.UnicodeBlock.of(cp);
            if (cp <= 0xFFFF && Character.UnicodeBlock.of((char) cp) != b) {
                charDiffs++;
            }
            if (b == Character.UnicodeBlock.SURROGATES_AREA) {
                sawSurrogatesArea = true;
            }
            if (b != prev) {
                transitions++;
                if (b != null) {
                    if (Character.UnicodeBlock.forName(b.toString()) != b) {
                        roundTripDiffs++;
                    }
                }
                prev = b;
            }
            if (b == null) {
                nullCount++;
            }
            int h = b == null ? -1 : b.toString().hashCode();
            planeSums[cp >>> 16] = planeSums[cp >>> 16] * 31 + h;
        }

        StringBuilder sb = new StringBuilder("planes");
        for (int p = 0; p < 17; p++) {
            sb.append(' ').append(Long.toHexString(planeSums[p]));
        }
        System.out.println(sb);
        System.out.println("scan charDiffs=" + charDiffs + " nullCount=" + nullCount
                + " transitions=" + transitions + " roundTripDiffs=" + roundTripDiffs
                + " sawSurrogatesArea=" + sawSurrogatesArea);
    }

    static void checkInvalidCodePoints() {
        int[] invalid = {-1, -0x10000, Integer.MIN_VALUE, 0x110000, Integer.MAX_VALUE};
        for (int cp : invalid) {
            try {
                Character.UnicodeBlock b = Character.UnicodeBlock.of(cp);
                System.out.println("invalid " + cp + ": " + b);
            } catch (Throwable t) {
                System.out.println("invalid " + cp + ": " + t.getClass().getName() + ": " + t.getMessage());
            }
        }
    }

    @SuppressWarnings("deprecation")
    static void checkForName() {
        try {
            Character.UnicodeBlock.forName(null);
            System.out.println("forName-null: unexpected success");
        } catch (Throwable t) {
            // Print class only; HotSpot adds a Helpful NPE message.
            System.out.println("forName-null: " + t.getClass().getName());
        }

        String[] names = {
            "", " ", "BOGUS", "\uD800",
            "BASIC_LATIN", "basic_latin", "Basic Latin", "basic latin", "BasicLatin", "basiclatin",
            "Basic_Latin", "BASIC-LATIN", "  Basic Latin  ", "Basic  Latin", "Basic\tLatin",
            "GREEK", "Greek", "Greek and Coptic", "GreekandCoptic", "GREEK_AND_COPTIC",
            "CYRILLIC_SUPPLEMENTARY", "Cyrillic Supplementary", "CyrillicSupplementary",
            "Cyrillic Supplement", "CyrillicSupplement", "CYRILLIC_SUPPLEMENT",
            "COMBINING_MARKS_FOR_SYMBOLS", "Combining Marks for Symbols", "CombiningMarksforSymbols",
            "Combining Diacritical Marks for Symbols", "CombiningDiacriticalMarksforSymbols",
            "COMBINING_DIACRITICAL_MARKS_FOR_SYMBOLS",
            "LATIN_1_SUPPLEMENT", "Latin-1 Supplement", "Latin-1Supplement", "Latin 1 Supplement", "Latin1Supplement",
            "ARABIC_PRESENTATION_FORMS_A", "Arabic Presentation Forms-A", "ArabicPresentationForms-A",
            "Arabic Presentation Forms A", "ArabicPresentationFormsA",
            "PHAGS_PA", "Phags-pa", "PHAGS-PA", "Phagspa",
            "SURROGATES_AREA", "surrogates_area", "Surrogates Area", "SURROGATESAREA",
            "NO_BLOCK", "No_Block", "NB",
            "ba\u017fic_latin", "bas\u0131c_latin", "basic_lat\u0130n",
        };
        for (String name : names) {
            try {
                Character.UnicodeBlock b = Character.UnicodeBlock.forName(name);
                System.out.println("forName [" + name + "]: " + b);
            } catch (Throwable t) {
                System.out.println("forName [" + name + "]: " + t.getClass().getName() + ": " + t.getMessage());
            }
        }
        System.out.println("forName-sa-eq: "
                + (Character.UnicodeBlock.forName("surrogates_area") == Character.UnicodeBlock.SURROGATES_AREA));

        Locale saved = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr"));
            System.out.println("tr-basic: " + Character.UnicodeBlock.forName("basic_latin"));
            System.out.println("tr-hiragana: " + Character.UnicodeBlock.forName("hiragana"));
        } finally {
            Locale.setDefault(saved);
        }
    }
}
