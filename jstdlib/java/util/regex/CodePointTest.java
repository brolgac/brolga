package java.util.regex;

/** A set of code points: what one character class, escape or literal of a pattern accepts. */
interface CodePointTest {
    boolean test(int cp);

    /**
     * A test the JVM applies to one char rather than one code point. It never accepts a
     * surrogate, so the only visible difference is at a surrogate pair that straddles the limit:
     * reading there fails without hitting the end.
     */
    record Narrow(CodePointTest accepts) implements CodePointTest {
        @Override
        public boolean test(int cp) {
            return accepts.test(cp);
        }
    }

    /** An ASCII letter in either case, named by its lower case form. */
    record EitherCase(int lower) implements CodePointTest {
        @Override
        public boolean test(int cp) {
            return (cp | 0x20) == lower;
        }
    }

    static CodePointTest exactly(int expected) {
        return cp -> cp == expected;
    }

    static CodePointTest between(int low, int high) {
        return cp -> cp >= low && cp <= high;
    }

    static CodePointTest any() {
        return cp -> true;
    }

    static CodePointTest not(CodePointTest inner) {
        return cp -> !inner.test(cp);
    }

    static CodePointTest either(CodePointTest a, CodePointTest b) {
        return cp -> a.test(cp) || b.test(cp);
    }

    static CodePointTest both(CodePointTest a, CodePointTest b) {
        return cp -> a.test(cp) && b.test(cp);
    }

    /** Code points whose general category is one of the bits of `mask` (bit n is category n). */
    static CodePointTest categories(int mask) {
        return cp -> (mask >> Character.getType(cp) & 1) != 0;
    }

    /** A literal compared without case: ASCII letters only, or by simple case mappings with UNICODE_CASE. */
    static CodePointTest literal(int expected, boolean ignoreCase, boolean unicodeCase) {
        if (!ignoreCase) {
            return exactly(expected);
        }
        if (!unicodeCase) {
            return isAsciiLetter(expected) ? new EitherCase(expected | 0x20) : exactly(expected);
        }
        int upper = Character.toUpperCase(expected);
        int lower = Character.toLowerCase(expected);
        if (upper == expected && lower == expected) {
            return exactly(expected);
        }
        int folded = Character.toLowerCase(upper);
        return cp -> cp == expected || Character.toUpperCase(cp) == upper || Character.toLowerCase(cp) == lower
                || Character.toLowerCase(Character.toUpperCase(cp)) == folded;
    }

    /** A set widened to accept the case variants of its members. */
    static CodePointTest caseless(CodePointTest inner, boolean unicodeCase) {
        if (!unicodeCase) {
            return cp -> inner.test(cp) || isAsciiLetter(cp) && inner.test(cp ^ 0x20);
        }
        return cp -> {
            if (inner.test(cp)) {
                return true;
            }
            int upper = Character.toUpperCase(cp);
            return inner.test(upper) || inner.test(Character.toLowerCase(cp))
                    || inner.test(Character.toLowerCase(upper));
        };
    }

    /** Whether two code points are equal ignoring case, as a back reference compares them. */
    static boolean sameIgnoringCase(int a, int b, boolean unicodeCase) {
        if (a == b) {
            return true;
        }
        if (!unicodeCase) {
            return isAsciiLetter(a) && (a ^ 0x20) == b;
        }
        int upperA = Character.toUpperCase(a);
        int upperB = Character.toUpperCase(b);
        return upperA == upperB || Character.toLowerCase(a) == Character.toLowerCase(b)
                || Character.toLowerCase(upperA) == Character.toLowerCase(upperB);
    }

    static boolean isAsciiLetter(int cp) {
        return cp >= 'a' && cp <= 'z' || cp >= 'A' && cp <= 'Z';
    }
}
