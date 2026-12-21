/**
 * Folds every code point's Character properties into checksums, per property and per plane,
 * so a difference names the property and the plane it is in.
 */
public class CharacterChecksum {
    static final int PROPERTIES = 32;
    static final String[] NAMES = {
        "getType", "getDirectionality", "getNumericValue", "digit36", "toLowerCase", "toUpperCase", "toTitleCase",
        "isLetter", "isDigit", "isLetterOrDigit", "isAlphabetic", "isUpperCase", "isLowerCase", "isTitleCase",
        "isSpaceChar", "isWhitespace", "isISOControl", "isIdentifierIgnorable", "isJavaIdentifierStart",
        "isJavaIdentifierPart", "isUnicodeIdentifierStart", "isUnicodeIdentifierPart", "isDefined", "isMirrored",
        "isIdeographic", "isEmoji", "isEmojiPresentation", "isEmojiModifier", "isEmojiModifierBase",
        "isEmojiComponent", "isExtendedPictographic", "charForms",
    };

    static int bit(boolean b) {
        return b ? 1 : 0;
    }

    public static void main(String[] args) {
        long[][] sums = new long[17][PROPERTIES];
        int[] values = new int[PROPERTIES];
        for (int cp = 0; cp <= Character.MAX_CODE_POINT; cp++) {
            properties(cp, values);
            long[] plane = sums[cp >>> 16];
            for (int p = 0; p < PROPERTIES; p++) {
                plane[p] = plane[p] * 31 + values[p];
            }
        }
        for (int p = 0; p < PROPERTIES; p++) {
            StringBuilder line = new StringBuilder(NAMES[p]);
            for (int plane = 0; plane < 17; plane++) {
                line.append(' ').append(Long.toHexString(sums[plane][p]));
            }
            System.out.println(line);
        }
        int[] outside = {-1, -0x10000, 0x110000, Integer.MAX_VALUE, Integer.MIN_VALUE};
        for (int cp : outside) {
            properties(cp, values);
            StringBuilder line = new StringBuilder("outside " + cp + ":");
            for (int v : values) {
                line.append(' ').append(v);
            }
            System.out.println(line);
        }
        caseMappedStrings();
        codePointHelpers();
    }

    static void properties(int cp, int[] v) {
        v[0] = Character.getType(cp);
        v[1] = Character.getDirectionality(cp);
        v[2] = Character.getNumericValue(cp);
        v[3] = Character.digit(cp, 36);
        v[4] = Character.toLowerCase(cp);
        v[5] = Character.toUpperCase(cp);
        v[6] = Character.toTitleCase(cp);
        v[7] = bit(Character.isLetter(cp));
        v[8] = bit(Character.isDigit(cp));
        v[9] = bit(Character.isLetterOrDigit(cp));
        v[10] = bit(Character.isAlphabetic(cp));
        v[11] = bit(Character.isUpperCase(cp));
        v[12] = bit(Character.isLowerCase(cp));
        v[13] = bit(Character.isTitleCase(cp));
        v[14] = bit(Character.isSpaceChar(cp));
        v[15] = bit(Character.isWhitespace(cp));
        v[16] = bit(Character.isISOControl(cp));
        v[17] = bit(Character.isIdentifierIgnorable(cp));
        v[18] = bit(Character.isJavaIdentifierStart(cp));
        v[19] = bit(Character.isJavaIdentifierPart(cp));
        v[20] = bit(Character.isUnicodeIdentifierStart(cp));
        v[21] = bit(Character.isUnicodeIdentifierPart(cp));
        v[22] = bit(Character.isDefined(cp));
        v[23] = bit(Character.isMirrored(cp));
        v[24] = bit(Character.isIdeographic(cp));
        v[25] = bit(Character.isEmoji(cp));
        v[26] = bit(Character.isEmojiPresentation(cp));
        v[27] = bit(Character.isEmojiModifier(cp));
        v[28] = bit(Character.isEmojiModifierBase(cp));
        v[29] = bit(Character.isEmojiComponent(cp));
        v[30] = bit(Character.isExtendedPictographic(cp));
        v[31] = cp >= 0 && cp <= 0xFFFF ? charForms((char) cp) : 0;
    }

    /** The char overloads, which must agree with the int ones on every BMP code point. */
    static int charForms(char c) {
        int h = Character.getType(c);
        h = h * 31 + Character.getDirectionality(c);
        h = h * 31 + Character.getNumericValue(c);
        h = h * 31 + Character.digit(c, 16);
        h = h * 31 + Character.toLowerCase(c);
        h = h * 31 + Character.toUpperCase(c);
        h = h * 31 + Character.toTitleCase(c);
        h = h * 2 + bit(Character.isLetter(c));
        h = h * 2 + bit(Character.isDigit(c));
        h = h * 2 + bit(Character.isUpperCase(c));
        h = h * 2 + bit(Character.isLowerCase(c));
        h = h * 2 + bit(Character.isTitleCase(c));
        h = h * 2 + bit(Character.isSpaceChar(c));
        h = h * 2 + bit(Character.isWhitespace(c));
        h = h * 2 + bit(Character.isJavaIdentifierStart(c));
        h = h * 2 + bit(Character.isJavaIdentifierPart(c));
        h = h * 2 + bit(Character.isUnicodeIdentifierPart(c));
        h = h * 2 + bit(Character.isDefined(c));
        h = h * 2 + bit(Character.isMirrored(c));
        h = h * 2 + bit(Character.isSurrogate(c));
        h = h * 2 + bit(Character.isHighSurrogate(c));
        h = h * 2 + bit(Character.isLowSurrogate(c));
        h = h * 2 + bit(Character.isLetterOrDigit(c));
        h = h * 2 + bit(Character.isIdentifierIgnorable(c));
        h = h * 2 + bit(Character.isJavaLetter(c));
        h = h * 2 + bit(Character.isJavaLetterOrDigit(c));
        h = h * 2 + bit(Character.isSpace(c));
        h = h * 31 + Character.reverseBytes(c);
        return h;
    }

    /** Full case mapping of runs of 128 code points, which covers SpecialCasing and Final_Sigma. */
    static void caseMappedStrings() {
        long upper = 0;
        long lower = 0;
        StringBuilder run = new StringBuilder();
        for (int cp = 0; cp <= Character.MAX_CODE_POINT; cp++) {
            if (Character.getType(cp) == Character.UNASSIGNED || Character.getType(cp) == Character.PRIVATE_USE) {
                continue;
            }
            run.appendCodePoint(cp);
            if (run.length() >= 128) {
                upper = fold(upper, run.toString().toUpperCase());
                lower = fold(lower, run.toString().toLowerCase());
                run.setLength(0);
            }
        }
        upper = fold(upper, run.toString().toUpperCase());
        lower = fold(lower, run.toString().toLowerCase());
        System.out.println("strings upper " + Long.toHexString(upper) + " lower " + Long.toHexString(lower));
        String[] sigma = {"Σ", "ΑΣ", "ΑΣ.", "Α.Σ", "ΑΣΑ", "Α'Σ'", "ΑΣ'Α", "ΆΣ", "ΑΣ́", "1Σ", "ΑΣ𝅥",
            "𐐀Σ", "ǅΣ", "Σͅ"};
        for (String s : sigma) {
            StringBuilder codes = new StringBuilder("sigma");
            for (char c : s.toLowerCase().toCharArray()) {
                codes.append(' ').append(Integer.toHexString(c));
            }
            System.out.println(codes);
        }
    }

    static long fold(long h, String s) {
        for (int i = 0; i < s.length(); i++) {
            h = h * 31 + s.charAt(i);
        }
        return h * 31 + s.length();
    }

    static void codePointHelpers() {
        long h = 0;
        char[] buf = new char[2];
        for (int cp = -2; cp <= Character.MAX_CODE_POINT + 2; cp += 251) {
            h = h * 31 + bit(Character.isValidCodePoint(cp));
            h = h * 31 + bit(Character.isBmpCodePoint(cp));
            h = h * 31 + bit(Character.isSupplementaryCodePoint(cp));
            if (Character.isValidCodePoint(cp)) {
                h = h * 31 + Character.charCount(cp);
                h = h * 31 + Character.highSurrogate(cp);
                h = h * 31 + Character.lowSurrogate(cp);
                int n = Character.toChars(cp, buf, 0);
                h = h * 31 + n + buf[0];
                h = h * 31 + Character.codePointAt(buf, 0, n);
                h = h * 31 + Character.toCodePoint(Character.highSurrogate(cp), Character.lowSurrogate(cp));
            }
        }
        System.out.println("helpers " + Long.toHexString(h));
        for (int radix = 1; radix <= 37; radix++) {
            StringBuilder line = new StringBuilder("forDigit " + radix + ":");
            for (int d = -1; d <= 37; d += 3) {
                line.append(' ').append((int) Character.forDigit(d, radix));
            }
            System.out.println(line);
        }
    }
}
