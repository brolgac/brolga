package java.util.regex;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/**
 * Parses a pattern into an Rx tree. Error descriptions and indices are the JDK's, as probes on
 * the JVM report them; the index usually names the character the parser stopped at.
 */
final class RegexParser {
    private final String pattern;
    private final String src;
    private int pos;
    private int flags;
    private int groupCount;
    private final HashMap<String, Integer> names = new HashMap<>();
    /** How many alternations enclose the parser's position; the whole pattern is depth 1. */
    private int depth;
    /** Whether the first item of the top-level sequence is a bare beginning-of-input anchor. */
    private boolean startsAnchored;
    /** Whether CANON_EQ was in force anywhere in the pattern. */
    private boolean canonEq;
    /** The flags given to Pattern.compile. */
    private final int initialFlags;
    /** The first unsupported construct met, reported once the whole pattern has parsed. */
    private String unsupported;
    /** Whether the last classItem joins the class's shared character set. */
    private boolean classItemIsChar;
    /** See widen(). */
    private boolean wideClasses;
    /** How many times widen() has run, so one term can tell whether it widened. */
    private int widenings;
    /** The code point of the term just parsed when it was a literal, or -1. */
    private int literalTerm = -1;
    /** Set by group() when the group it just parsed captures; concatenation() reads and clears it. */
    private boolean capturedGroup;
    /** Whether that literal is wide when it stands alone; see widenLone. */
    private boolean literalTermWide;
    /** Stands for the unknown code point of a \N{name} escape. */
    private static final int NAMED_CHARACTER = -1;

    RegexParser(String pattern, int flags) {
        this.pattern = pattern;
        this.flags = flags;
        this.initialFlags = flags;
        this.src = (flags & Pattern.LITERAL) != 0 ? pattern : expandQuotes(pattern);
        checkCanonEq();
    }

    int groupCount() {
        return groupCount;
    }

    HashMap<String, Integer> names() {
        return names;
    }

    /** The flags in effect at the end of the pattern: the compile flags with top-level inline flags applied. */
    int flags() {
        return flags;
    }

    /** Whether the pattern is a top-level sequence starting with a bare \A, or ^ without MULTILINE. */
    boolean anchored() {
        return startsAnchored;
    }

    boolean hasSurrogates() {
        return hasSurrogates(0);
    }

    private boolean hasSurrogates(int from) {
        for (int i = from; i < src.length(); i++) {
            if (Character.isSurrogate(src.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    Rx parse() {
        if ((flags & Pattern.LITERAL) != 0) {
            List<Rx> items = new ArrayList<>();
            for (int i = 0; i < src.length(); ) {
                int cp = src.codePointAt(i);
                items.add(literal(cp));
                i += Character.charCount(cp);
            }
            if (canonEq) {
                throw new UnsupportedOperationException("Pattern.CANON_EQ is not supported");
            }
            return new Rx.Sequence(items);
        }
        Rx rx = alternation();
        if (pos < src.length()) {
            throw syntaxErrorBefore("Unmatched closing ')'", pos);
        }
        if (rx instanceof Rx.Choice) {
            startsAnchored = false;
        }
        if (unsupported == null && canonEq) {
            unsupported = "Pattern.CANON_EQ is not supported";
        }
        if (unsupported != null) {
            throw new UnsupportedOperationException(unsupported);
        }
        return rx;
    }

    /**
     * Rewrites each \Q...\E span as escaped text, so the rest of the parser sees ordinary escapes.
     * A span without \E runs to the end of the pattern. Error indices count positions in this text,
     * so it escapes exactly what the JVM does, including \x3n for a digit that opens a span.
     */
    private static String expandQuotes(String pattern) {
        if (pattern.indexOf("\\Q") < 0) {
            return pattern;
        }
        StringBuilder out = new StringBuilder(pattern.length() + 16);
        int i = 0;
        while (i < pattern.length()) {
            char c = pattern.charAt(i);
            if (c != '\\' || i + 1 == pattern.length()) {
                out.append(c);
                i++;
                continue;
            }
            char next = pattern.charAt(i + 1);
            if (next != 'Q') {
                out.append(c).append(next);
                i += 2;
                continue;
            }
            int end = pattern.indexOf("\\E", i + 2);
            int stop = end < 0 ? pattern.length() : end;
            for (int k = i + 2; k < stop; k++) {
                char q = pattern.charAt(k);
                if (k == i + 2 && q >= '0' && q <= '9') {
                    out.append("\\x3");
                } else if (q < 0x80 && !Character.isLetterOrDigit(q)) {
                    out.append('\\');
                }
                out.append(q);
            }
            i = end < 0 ? stop : end + 2;
        }
        return out.toString();
    }

    /** Notes CANON_EQ in force; it is reported once the whole pattern has parsed. */
    private void checkCanonEq() {
        canonEq |= (flags & Pattern.CANON_EQ) != 0;
    }

    /** Notes a construct this library does not implement; the first is reported after parsing. */
    private void unsupported(String message) {
        if (unsupported == null) {
            unsupported = message;
        }
    }

    /**
     * \N{name}, with pos at the N. The name table is not carried, so any name parses and is
     * reported as unsupported. Returns NAMED_CHARACTER in place of the code point.
     */
    private int characterName() {
        pos++;
        skipFiller();
        if (atEnd() || current() != '{') {
            throw syntaxError("Illegal character name escape sequence", pos);
        }
        pos++;
        int close = src.indexOf('}', pos);
        if (close < 0) {
            int last = Math.max(src.codePointCount(0, pos), src.codePointCount(0, src.length()) - 1);
            throw new PatternSyntaxException("Unclosed character name escape sequence", pattern, last);
        }
        pos = close + 1;
        unsupported("\\N{...}: Unicode character names are not supported");
        return NAMED_CHARACTER;
    }

    // --- Structure ---

    private Rx alternation() {
        depth++;
        List<Rx> options = new ArrayList<>();
        options.add(concatenation());
        while (true) {
            skipFiller();
            if (atEnd() || current() != '|') {
                break;
            }
            pos++;
            options.add(concatenation());
        }
        depth--;
        return options.size() == 1 ? options.get(0) : new Rx.Choice(options);
    }

    private Rx concatenation() {
        List<Rx> items = new ArrayList<>();
        // The current run of unquantified literals, and whether its first one is wide alone.
        int run = 0;
        boolean runWide = false;
        while (true) {
            skipFiller();
            if (atEnd()) {
                break;
            }
            char c = current();
            if (c == '|' || c == ')') {
                break;
            }
            if (c == '*' || c == '+' || c == '?') {
                pos++;
                skipFiller();
                throw syntaxErrorBefore("Dangling meta character '" + c + "'", pos);
            }
            // A counted repeat with no term before it repeats the empty string, as on the JVM.
            literalTerm = -1;
            Rx unit = c == '{' ? new Rx.Empty() : term();
            boolean literal = c != '(' && literalTerm >= 0;
            boolean wide = literalTermWide;
            if (unit == null || !literal) {
                widenLone(run, runWide);
                run = 0;
            }
            if (unit != null) {
                boolean capture = c == '(' && capturedGroup;
                capturedGroup = false;
                Rx item = quantified(unit, c == '(', capture);
                if (literal && item == unit) {
                    runWide = run == 0 ? wide : runWide;
                    run++;
                } else if (literal) {
                    widenLone(run, runWide);
                    widenLone(1, wide);
                    run = 0;
                }
                if (depth == 1 && items.isEmpty() && c != '(' && item instanceof Rx.Anchor a
                        && a.kind() == RegexCode.BEGIN) {
                    startsAnchored = true;
                }
                items.add(item);
            }
        }
        widenLone(run, runWide);
        return items.size() == 1 ? items.get(0) : new Rx.Sequence(items);
    }

    /**
     * Notes that the pattern has a wide class: one the JVM matches by code point rather than by
     * char. Such a pattern never starts a match between the halves of a surrogate pair. Wide are
     * negations, Unicode properties and scripts, Unicode-case comparisons, and anything that
     * reaches surrogates or supplementary code points. ASCII and POSIX classes, '.', and plain
     * BMP characters and ranges are not.
     */
    private void widen() {
        wideClasses = true;
        widenings++;
    }

    /** One code point from `test`, narrow when building it widened nothing since `before`. */
    private Rx one(CodePointTest test, int before) {
        return new Rx.One(widenings == before ? new CodePointTest.Narrow(test) : test);
    }

    /** Under CANON_EQ the JVM measures a bracketed class or a \\p property as having no length. */
    private Rx classOrProperty(CodePointTest test, int before) {
        return (flags & Pattern.CANON_EQ) != 0 ? new Rx.One(LookBehindLimit.UNMEASURED) : one(test, before);
    }

    /**
     * A literal standing alone, outside a run of two or more, is wide when it is supplementary,
     * a surrogate, or compared with Unicode case folding and cased.
     */
    private void widenLone(int run, boolean wide) {
        if (run == 1 && wide) {
            widen();
        }
    }

    boolean hasWideClasses() {
        return wideClasses;
    }

    /** Whether Unicode case folding applies to `cp` and changes it. */
    private boolean unicodeCased(int cp) {
        return flagSet(Pattern.CASE_INSENSITIVE) && flagSet(Pattern.UNICODE_CASE)
                && (Character.toUpperCase(cp) != cp || Character.toLowerCase(cp) != cp);
    }

    private static boolean outsideBmpChars(int low, int high) {
        return high >= Character.MIN_SUPPLEMENTARY_CODE_POINT
                || low <= Character.MAX_SURROGATE && high >= Character.MIN_SURROGATE;
    }

    private Rx quantified(Rx unit, boolean group, boolean capture) {
        skipFiller();
        if (atEnd()) {
            return unit;
        }
        int min;
        int max;
        boolean open = false;
        switch (current()) {
            case '*' -> {
                pos++;
                min = 0;
                max = Integer.MAX_VALUE;
                open = true;
            }
            case '+' -> {
                pos++;
                min = 1;
                max = Integer.MAX_VALUE;
                open = true;
            }
            case '?' -> {
                pos++;
                min = 0;
                max = 1;
            }
            case '{' -> {
                int brace = pos;
                pos++;
                if (atEnd() || !isDigit(current())) {
                    throw syntaxError("Illegal repetition", brace + 1);
                }
                min = number();
                skipFiller();
                if (!atEnd() && current() == ',') {
                    pos++;
                    skipFiller();
                    open = atEnd() || !isDigit(current());
                    max = open ? Integer.MAX_VALUE : number();
                } else {
                    max = min;
                }
                skipFiller();
                if (atEnd() || current() != '}') {
                    throw syntaxError("Unclosed counted closure", pos);
                }
                if (max < min) {
                    throw syntaxError("Illegal repetition range", pos);
                }
                pos++;
            }
            default -> {
                return unit;
            }
        }
        int mode = Rx.GREEDY;
        skipFiller();
        if (!atEnd() && current() == '?') {
            pos++;
            mode = Rx.LAZY;
        } else if (!atEnd() && current() == '+') {
            pos++;
            mode = Rx.POSSESSIVE;
        }
        // A repeated \R takes \r\n whole, as on the JVM.
        Rx body = unit instanceof Rx.LineBreak ? new Rx.Atomic(unit) : unit;
        return new Rx.Repeat(body, min, max, mode, group, open, capture);
    }

    /** A repetition count; filler between its digits is skipped. */
    private int number() {
        int value = 0;
        while (true) {
            if (atEnd() || !isDigit(current())) {
                int digitsEnd = pos;
                skipFiller();
                if (pos == digitsEnd || atEnd() || !isDigit(current())) {
                    pos = digitsEnd;
                    return value;
                }
            }
            int digit = current() - '0';
            if (value > (Integer.MAX_VALUE - digit) / 10) {
                throw syntaxError("Illegal repetition range", pos);
            }
            value = value * 10 + digit;
            pos++;
        }
    }

    private Rx term() {
        char c = current();
        switch (c) {
            case '(':
                return group();
            case '[': {
                pos++;
                int before = widenings;
                return classOrProperty(charClass(), before);
            }
            case '.':
                pos++;
                return new Rx.One(dot());
            case '^':
                pos++;
                return new Rx.Anchor(flagSet(Pattern.MULTILINE) ? lineKind(RegexCode.BEGIN_LINE) : RegexCode.BEGIN);
            case '$':
                pos++;
                return new Rx.Anchor(lineKind(flagSet(Pattern.MULTILINE) ? RegexCode.END_LINE_MULTI : RegexCode.END_LINE));
            case '\\':
                return backslash();
            default:
                int cp = src.codePointAt(pos);
                pos += Character.charCount(cp);
                return literal(cp);
        }
    }

    private int lineKind(int kind) {
        return flagSet(Pattern.UNIX_LINES) ? kind | RegexCode.UNIX : kind;
    }

    private CodePointTest dot() {
        if (flagSet(Pattern.DOTALL)) {
            return CodePointTest.any();
        }
        if (flagSet(Pattern.UNIX_LINES)) {
            return cp -> cp != '\n';
        }
        return cp -> !RegexCode.isLineTerminator(cp);
    }

    private Rx literal(int cp) {
        literalTerm = cp;
        literalTermWide = unicodeCased(cp) || outsideBmpChars(cp, cp);
        if (flagSet(Pattern.CASE_INSENSITIVE)) {
            CodePointTest test = CodePointTest.literal(cp, true, flagSet(Pattern.UNICODE_CASE));
            return new Rx.One(literalTermWide ? test : new CodePointTest.Narrow(test));
        }
        return new Rx.Literal(cp);
    }

    private Rx group() {
        pos++;
        int outerFlags = flags;
        skipFiller();
        if (atEnd() || current() != '?') {
            int index = ++groupCount;
            Rx body = alternation();
            close(outerFlags);
            capturedGroup = true;
            return new Rx.Capture(index, body);
        }
        pos++;
        skipFiller();
        if (atEnd()) {
            throw syntaxError("Unknown inline modifier", pos);
        }
        char kind = current();
        switch (kind) {
            case ':': {
                pos++;
                Rx body = alternation();
                close(outerFlags);
                return body;
            }
            case '=':
            case '!': {
                pos++;
                Rx body = alternation();
                close(outerFlags);
                return new Rx.Look(body, RegexCode.AHEAD, kind == '!');
            }
            case '>': {
                pos++;
                Rx body = alternation();
                close(outerFlags);
                return new Rx.Atomic(body);
            }
            case '<': {
                pos++;
                skipFiller();
                if (!atEnd() && (current() == '=' || current() == '!')) {
                    // The JVM counts lengths in code points for a lookbehind with surrogates at or after it.
                    int direction = hasSurrogates(pos) ? RegexCode.BEHIND_BY_CODE_POINTS : RegexCode.BEHIND;
                    boolean negative = current() == '!';
                    pos++;
                    Rx body = alternation();
                    skipFiller();
                    // The body is judged before the closing ')' is looked for.
                    if (judgesLookBehind() && !LookBehindLimit.bounded(body)) {
                        throw syntaxErrorBefore("Look-behind group does not have an obvious maximum length", pos);
                    }
                    close(outerFlags);
                    return new Rx.Look(body, direction, negative);
                }
                String name = groupName();
                if (names.containsKey(name)) {
                    throw syntaxError("Named capturing group <" + name + "> is already defined", pos - 1);
                }
                int index = ++groupCount;
                names.put(name, index);
                Rx body = alternation();
                close(outerFlags);
                capturedGroup = true;
                return new Rx.Capture(index, body);
            }
            case '$':
            case '@':
                throw syntaxError("Unknown group type", pos);
            default:
                return inlineFlags(outerFlags);
        }
    }

    /**
     * Compiled with CANON_EQ, the JVM judges a lookbehind in its rewritten pattern. The rewrite
     * turns each character with a canonical decomposition, and each nonspacing mark that follows
     * a plain character, into an alternation of its equivalents. A pattern without either is
     * judged as written; the rest are left to the CANON_EQ report after parsing. An inline (?c)
     * rewrites nothing.
     */
    private boolean judgesLookBehind() {
        if ((initialFlags & Pattern.CANON_EQ) == 0) {
            return true;
        }
        int previous = -1;
        for (int i = 0; i < src.length(); ) {
            int cp = src.codePointAt(i);
            if (decomposes(cp) || Character.getType(cp) == Character.NON_SPACING_MARK && rewritesAfter(previous)) {
                return false;
            }
            previous = cp;
            i += Character.charCount(cp);
        }
        return true;
    }

    /** Whether the CANON_EQ rewrite joins a nonspacing mark to the character `cp` before it. */
    private static boolean rewritesAfter(int cp) {
        if (cp < 0 || "$()*+.?[\\]^{|}".indexOf(cp) >= 0) {
            return false;
        }
        int type = Character.getType(cp);
        return type != Character.UNASSIGNED && type != Character.CONTROL && type != Character.LINE_SEPARATOR
                && type != Character.PARAGRAPH_SEPARATOR;
    }

    /** Whether `cp` has a canonical decomposition. */
    private static native boolean decomposes(int cp);

    private void close(int outerFlags) {
        skipFiller();
        if (atEnd() || current() != ')') {
            throw syntaxError("Unclosed group", src.length());
        }
        pos++;
        flags = outerFlags;
    }

    /** (?flags) changes the flags for the rest of the enclosing group; (?flags:X) only inside X. */
    private Rx inlineFlags(int outerFlags) {
        boolean on = true;
        while (true) {
            // A flag group can turn on COMMENTS, after which filler is skipped within it.
            skipFiller();
            if (atEnd()) {
                throw syntaxError("Unknown inline modifier", pos);
            }
            char c = current();
            int bit;
            switch (c) {
                case 'i' -> bit = Pattern.CASE_INSENSITIVE;
                case 'd' -> bit = Pattern.UNIX_LINES;
                case 'm' -> bit = Pattern.MULTILINE;
                case 's' -> bit = Pattern.DOTALL;
                case 'u' -> bit = Pattern.UNICODE_CASE;
                case 'x' -> bit = Pattern.COMMENTS;
                case 'c' -> bit = Pattern.CANON_EQ;
                case 'U' -> bit = on ? Pattern.UNICODE_CHARACTER_CLASS | Pattern.UNICODE_CASE
                        : Pattern.UNICODE_CHARACTER_CLASS;
                case '-' -> {
                    if (!on) {
                        throw syntaxError("Unknown inline modifier", pos);
                    }
                    on = false;
                    pos++;
                    continue;
                }
                case ')' -> {
                    pos++;
                    checkCanonEq();
                    return null;
                }
                case ':' -> {
                    pos++;
                    checkCanonEq();
                    Rx body = alternation();
                    close(outerFlags);
                    return body;
                }
                default -> throw syntaxError("Unknown inline modifier", pos);
            }
            flags = on ? flags | bit : flags & ~bit;
            pos++;
        }
    }

    /** A group name and its closing '>'. Under COMMENTS, filler may come before any of its chars. */
    private String groupName() {
        skipFiller();
        if (atEnd() || !CodePointTest.isAsciiLetter(current())) {
            throw syntaxError("capturing group name does not start with a Latin letter", pos);
        }
        StringBuilder name = new StringBuilder();
        while (!atEnd() && (CodePointTest.isAsciiLetter(current()) || isDigit(current()))) {
            name.append(current());
            pos++;
            skipFiller();
        }
        if (atEnd() || current() != '>') {
            throw syntaxError("named capturing group is missing trailing '>'", pos);
        }
        pos++;
        return name.toString();
    }

    // --- Escapes ---

    /*
     * Under COMMENTS, filler may come before each char an escape reads after its letter: digits,
     * names, and the brace that opens \x{...}, \p{...}, \N{...} or \b{g}. An error then points
     * past the filler.
     */

    private Rx backslash() {
        pos++;
        if (atEnd()) {
            // Inside a group the JVM reads past the end before it notices the group is open.
            if (depth > 1) {
                throw new PatternSyntaxException("Unclosed group", pattern, src.codePointCount(0, pos) + 1);
            }
            throw syntaxError("Unescaped trailing backslash", pos);
        }
        char c = current();
        switch (c) {
            case '1', '2', '3', '4', '5', '6', '7', '8', '9':
                return backReference();
            case 'k': {
                pos++;
                skipFiller();
                if (atEnd() || current() != '<') {
                    throw syntaxError("\\k is not followed by '<' for named capturing group", pos);
                }
                pos++;
                String name = groupName();
                Integer index = names.get(name);
                if (index == null) {
                    throw syntaxError("named capturing group <" + name + "> does not exist", pos - 1);
                }
                return new Rx.BackReference(index, flagSet(Pattern.CASE_INSENSITIVE), flagSet(Pattern.UNICODE_CASE));
            }
            case 'b': {
                pos++;
                int afterB = pos;
                skipFiller();
                if (src.startsWith("{g", pos)) {
                    pos += 2;
                    skipFiller();
                    if (atEnd() || current() != '}') {
                        throw syntaxError("Illegal/unsupported escape sequence", pos);
                    }
                    pos++;
                    unsupported("\\b{g}: grapheme cluster boundaries are not supported");
                    return new Rx.Empty();
                }
                pos = afterB;
                return new Rx.Anchor(wordKind(RegexCode.WORD));
            }
            case 'B':
                pos++;
                return new Rx.Anchor(wordKind(RegexCode.NOT_WORD));
            case 'A':
                pos++;
                return new Rx.Anchor(RegexCode.BEGIN);
            case 'G':
                pos++;
                return new Rx.Anchor(RegexCode.LAST_MATCH);
            case 'Z':
                pos++;
                return new Rx.Anchor(lineKind(RegexCode.END_LINE));
            case 'z':
                pos++;
                return new Rx.Anchor(RegexCode.END);
            case 'R':
                pos++;
                return new Rx.LineBreak();
            case 'X':
                pos++;
                unsupported("\\X: grapheme clusters are not supported");
                return new Rx.One(LookBehindLimit.UNMEASURED);
            case 'N':
                characterName();
                return new Rx.One(CodePointTest.any());
            case 'd', 'D', 's', 'S', 'w', 'W', 'h', 'H', 'v', 'V': {
                pos++;
                int before = widenings;
                return one(predefined(c), before);
            }
            case 'p', 'P': {
                int before = widenings;
                return classOrProperty(property(), before);
            }
            default:
                return literal(escapedCodePoint());
        }
    }

    private int wordKind(int kind) {
        return flagSet(Pattern.UNICODE_CHARACTER_CLASS) ? kind | RegexCode.UNICODE : kind;
    }

    /** \n: the first digit always counts; later digits join while the number names an existing group. */
    private Rx backReference() {
        int group = current() - '0';
        pos++;
        while (!atEnd() && isDigit(current())) {
            int longer = group * 10 + (current() - '0');
            if (longer > groupCount) {
                break;
            }
            group = longer;
            pos++;
        }
        return new Rx.BackReference(group, flagSet(Pattern.CASE_INSENSITIVE), flagSet(Pattern.UNICODE_CASE));
    }

    private CodePointTest predefined(char letter) {
        CodePointTest test = RegexProperties.predefined(Character.toLowerCase(letter),
                flagSet(Pattern.UNICODE_CHARACTER_CLASS));
        boolean unicodeOnly = letter == 'd' || letter == 's' || letter == 'w';
        if (Character.isUpperCase(letter) || unicodeOnly && flagSet(Pattern.UNICODE_CHARACTER_CLASS)) {
            widen();
        }
        return Character.isUpperCase(letter) ? CodePointTest.not(test) : test;
    }

    /** \p{name}, \pX and their \P negations; pos is at the p. */
    private CodePointTest property() {
        boolean negate = current() == 'P';
        pos++;
        skipFiller();
        String name;
        int nameEnd;
        if (!atEnd() && current() == '{') {
            pos++;
            // Filler before the name is skipped; after that, filler stays in the name, and a
            // '}' inside a comment does not close it.
            skipFiller();
            int start = pos;
            while (true) {
                skipFiller();
                if (atEnd()) {
                    throw syntaxError("Unclosed character family", pos);
                }
                if (current() == '}') {
                    break;
                }
                pos++;
            }
            name = src.substring(start, pos);
            nameEnd = pos;
            pos++;
            if (name.isEmpty()) {
                throw syntaxError("Empty character family", nameEnd);
            }
        } else if (atEnd()) {
            name = "\0";
            nameEnd = pos;
        } else {
            int cp = src.codePointAt(pos);
            name = new String(Character.toChars(cp));
            nameEnd = pos;
            pos += Character.charCount(cp);
        }
        CodePointTest test = RegexProperties.named(name, flagSet(Pattern.UNICODE_CHARACTER_CLASS));
        if (test == null) {
            int eq = name.indexOf('=');
            if (eq >= 0) {
                throw syntaxError("Unknown Unicode property {name=<" + name.substring(0, eq).toLowerCase(Locale.ROOT) + ">, value=<"
                        + name.substring(eq + 1) + ">}", nameEnd);
            }
            throw syntaxError("Unknown character property name {" + name + "}", nameEnd);
        }
        if (negate || !RegexProperties.isAsciiClass(name, flagSet(Pattern.UNICODE_CHARACTER_CLASS))) {
            widen();
        }
        // Case-insensitive matching widens only the case properties; the JVM leaves the rest as is.
        if (flagSet(Pattern.CASE_INSENSITIVE)) {
            CodePointTest cased = RegexProperties.withoutCase(name, flagSet(Pattern.UNICODE_CHARACTER_CLASS));
            if (cased != null) {
                test = cased;
            }
        }
        return negate ? CodePointTest.not(test) : test;
    }

    /** A character escape such as \t, \x41, A, \0101 or \cA; pos is at the char after the backslash. */
    private int escapedCodePoint() {
        char c = current();
        switch (c) {
            case 't':
                pos++;
                return '\t';
            case 'n':
                pos++;
                return '\n';
            case 'r':
                pos++;
                return '\r';
            case 'f':
                pos++;
                return '\f';
            case 'a':
                pos++;
                return 0x07;
            case 'e':
                pos++;
                return 0x1B;
            case '0':
                return octal();
            case 'x':
                return hex();
            case 'u':
                return unicodeEscape();
            case 'c': {
                pos++;
                // The control letter can follow filler; filler that runs to the end is an error
                // the JVM reports as internal.
                int afterC = pos;
                skipFiller();
                if (atEnd()) {
                    throw pos > afterC ? syntaxError("Unexpected internal error", src.length())
                            : syntaxError("Illegal control escape sequence", pos - 1);
                }
                int cp = src.codePointAt(pos);
                pos += Character.charCount(cp);
                return cp ^ 64;
            }
            default:
                if (CodePointTest.isAsciiLetter(c)) {
                    throw syntaxError("Illegal/unsupported escape sequence", pos);
                }
                int cp = src.codePointAt(pos);
                pos += Character.charCount(cp);
                return cp;
        }
    }

    private int octal() {
        pos++;
        skipFiller();
        if (atEnd() || !isOctal(current())) {
            throw syntaxError("Illegal octal escape sequence", pos);
        }
        int value = current() - '0';
        pos++;
        skipFiller();
        if (!atEnd() && isOctal(current())) {
            value = value * 8 + (current() - '0');
            pos++;
            skipFiller();
            if (value < 040 && !atEnd() && isOctal(current())) {
                value = value * 8 + (current() - '0');
                pos++;
            }
        }
        return value;
    }

    private int hex() {
        pos++;
        skipFiller();
        if (!atEnd() && current() == '{') {
            pos++;
            skipFiller();
            if (atEnd() || hexValue(current()) < 0) {
                throw syntaxErrorBefore("Illegal hexadecimal escape sequence", pos);
            }
            int value = 0;
            while (!atEnd() && hexValue(current()) >= 0) {
                value = value * 16 + hexValue(current());
                if (value > Character.MAX_CODE_POINT) {
                    throw syntaxError("Hexadecimal codepoint is too big", pos);
                }
                pos++;
                skipFiller();
            }
            if (atEnd() || current() != '}') {
                throw syntaxError("Unclosed hexadecimal escape sequence", pos);
            }
            pos++;
            return value;
        }
        return hexDigits(2, "Illegal hexadecimal escape sequence");
    }

    private int unicodeEscape() {
        pos++;
        int value = hexDigits(4, "Illegal Unicode escape sequence");
        if (Character.isHighSurrogate((char) value) && src.startsWith("\\u", pos) && pos + 6 <= src.length()) {
            int save = pos;
            pos += 2;
            int low = hexDigitsOrMinus(4);
            if (low >= 0 && Character.isLowSurrogate((char) low)) {
                return Character.toCodePoint((char) value, (char) low);
            }
            pos = save;
        }
        return value;
    }

    private int hexDigits(int count, String description) {
        int value = 0;
        for (int i = 0; i < count; i++) {
            skipFiller();
            int digit = atEnd() ? -1 : hexValue(current());
            if (digit < 0) {
                throw syntaxError(description, pos);
            }
            value = value * 16 + digit;
            pos++;
        }
        return value;
    }

    private int hexDigitsOrMinus(int count) {
        int value = 0;
        for (int i = 0; i < count; i++) {
            int digit = atEnd() ? -1 : hexValue(current());
            if (digit < 0) {
                return -1;
            }
            value = value * 16 + digit;
            pos++;
        }
        return value;
    }

    // --- Character classes ---

    /** A class after its '[': an optional ^, then members up to the closing ']', which it consumes. */
    private CodePointTest charClass() {
        // Only a '^' right after the '[' negates, even under COMMENTS.
        boolean negate = false;
        if (!atEnd() && current() == '^') {
            negate = true;
            widen();
            pos++;
        }
        skipFiller();
        CodePointTest members = classMembers(true);
        pos++;
        return negate ? CodePointTest.not(members) : members;
    }

    /**
     * Members up to the class's closing ']', which is left unread. Right after the '[' a ']' is
     * a member. Members unite; && intersects what came before with what follows.
     *
     * The JVM's handling of && is reproduced exactly, quirks included. Single characters below
     * U+0100 gather into one set per class that rejoins the result after every such character,
     * even after an intersection. A && with nothing after it, before ']' or another &, intersects the result
     * with the last member alone, which leaves just that member.
     */
    private CodePointTest classMembers(boolean atOpen) {
        // The result is base, united with chars when withChars is set.
        CodePointTest base = null;
        CodePointTest chars = null;
        boolean withChars = false;
        // Whether a union has formed since the start or the last &&.
        boolean united = false;
        CodePointTest last = null;
        boolean lastIsChars = false;
        boolean first = atOpen;
        while (true) {
            skipFiller();
            if (atEnd()) {
                throw syntaxErrorBefore("Unclosed character class", src.length());
            }
            char c = current();
            if (c == ']' && !first) {
                CodePointTest result = classResult(base, chars, withChars);
                return result == null ? cp -> false : result;
            }
            first = false;
            boolean dropped = false;
            boolean intersect = false;
            if (c == '&') {
                // Filler after a single & joins it to a following &. Otherwise the & is dropped,
                // and the member after the filler is read with [ and ] as plain characters.
                pos++;
                int afterAmpersand = pos;
                skipFiller();
                if (atEnd()) {
                    throw syntaxErrorBefore("Unclosed character class", src.length());
                }
                intersect = current() == '&';
                dropped = !intersect && pos > afterAmpersand;
                if (!intersect && !dropped) {
                    pos = afterAmpersand - 1;
                }
            }
            if (intersect) {
                pos++;
                int after = pos;
                CodePointTest result = classResult(base, chars, withChars);
                CodePointTest right = intersectionOperand();
                if (right == null) {
                    if (result == null) {
                        throw syntaxErrorBefore("Bad class syntax", after);
                    }
                    if (lastIsChars && united) {
                        throw syntaxErrorBefore("Bad intersection syntax", after);
                    }
                    base = CodePointTest.both(result, lastIsChars ? chars : last);
                } else {
                    base = result == null ? right : CodePointTest.both(result, right);
                    last = right;
                    lastIsChars = false;
                }
                withChars = false;
                united = false;
                continue;
            }
            boolean empty = base == null && !withChars;
            if (c == '[' && !dropped) {
                pos++;
                last = charClass();
                lastIsChars = false;
            } else {
                last = classItem();
                lastIsChars = classItemIsChar;
            }
            if (lastIsChars) {
                chars = chars == null ? last : CodePointTest.either(chars, last);
                united |= base != null;
                withChars = true;
            } else {
                base = base == null ? last : CodePointTest.either(base, last);
                united |= !empty;
            }
        }
    }

    private static CodePointTest classResult(CodePointTest base, CodePointTest chars, boolean withChars) {
        if (!withChars) {
            return base;
        }
        return base == null ? chars : CodePointTest.either(base, chars);
    }

    /**
     * The right side of &&, or null when it is empty: nested classes up to the first other
     * member, which takes the rest of the class with it.
     */
    private CodePointTest intersectionOperand() {
        CodePointTest right = null;
        while (true) {
            skipFiller();
            if (atEnd()) {
                throw syntaxErrorBefore("Unclosed character class", src.length());
            }
            char c = current();
            if (c == ']' || c == '&') {
                return right;
            }
            CodePointTest part;
            if (c == '[') {
                pos++;
                part = charClass();
            } else {
                part = classMembers(false);
            }
            right = right == null ? part : CodePointTest.either(right, part);
        }
    }

    /**
     * One member of a class: a code point, a range, or an escape standing for a set. Sets
     * classItemIsChar to whether it joins the shared character set.
     */
    private CodePointTest classItem() {
        classItemIsChar = false;
        int low;
        if (current() == '\\') {
            pos++;
            if (atEnd()) {
                throw syntaxError("Unclosed character class", pos);
            }
            char c = current();
            if (c == 'v' && src.startsWith("-", pos + 1)) {
                // Right before a '-', \v is the one character U+000B.
                pos++;
                low = 0x0B;
            } else if (isSetEscape(c)) {
                return classSetEscape(c);
            } else {
                low = classCodePointEscape();
            }
        } else {
            low = src.codePointAt(pos);
            pos += Character.charCount(low);
        }
        skipFiller();
        if (atEnd() || current() != '-') {
            classItemIsChar = sharesCharSet(low);
            return classSingle(low);
        }
        int dash = pos;
        if (dash + 1 >= src.length()) {
            throw syntaxError("Illegal character range", dash + 1);
        }
        char after = src.charAt(dash + 1);
        if (after == ']' || after == '[') {
            classItemIsChar = sharesCharSet(low);
            return classSingle(low);
        }
        pos++;
        int high;
        if (current() == '\\') {
            pos++;
            if (atEnd()) {
                // The missing escape reads as code point 0.
                throw syntaxError(low > 0 ? "Illegal character range" : "Unclosed character class", pos);
            }
            char c = current();
            if (c == 'p' || c == 'P') {
                throw syntaxError("Illegal/unsupported escape sequence", pos);
            }
            if (c == 'v') {
                pos++;
                high = 0x0B;
            } else if (isSetEscape(c)) {
                throw syntaxError("Illegal character range", pos);
            } else {
                high = classCodePointEscape();
            }
        } else {
            high = src.codePointAt(pos);
            pos += Character.charCount(high);
        }
        if (low == NAMED_CHARACTER || high == NAMED_CHARACTER) {
            return CodePointTest.any();
        }
        if (high < low) {
            skipFiller();
            throw syntaxErrorBefore("Illegal character range", pos);
        }
        if (flagSet(Pattern.CASE_INSENSITIVE) || outsideBmpChars(low, high)) {
            widen();
        }
        CodePointTest range = CodePointTest.between(low, high);
        return flagSet(Pattern.CASE_INSENSITIVE) ? CodePointTest.caseless(range, flagSet(Pattern.UNICODE_CASE)) : range;
    }

    /**
     * Whether a single class character joins the class's shared character set: those below
     * U+0100, except ones with a case partner above U+00FF when Unicode case folding applies.
     */
    private boolean sharesCharSet(int cp) {
        if (cp >= 0x100) {
            return false;
        }
        return !(flagSet(Pattern.CASE_INSENSITIVE) && flagSet(Pattern.UNICODE_CASE) && "IKSiks\u00b5\u00c5\u00e5\u00ff".indexOf(cp) >= 0);
    }

    private CodePointTest classSingle(int cp) {
        if (outsideBmpChars(cp, cp) || !sharesCharSet(cp) && unicodeCased(cp)) {
            widen();
        }
        return CodePointTest.literal(cp, flagSet(Pattern.CASE_INSENSITIVE), flagSet(Pattern.UNICODE_CASE));
    }

    private static boolean isSetEscape(char c) {
        return switch (c) {
            case 'd', 'D', 's', 'S', 'w', 'W', 'h', 'H', 'v', 'V', 'p', 'P' -> true;
            default -> false;
        };
    }

    private CodePointTest classSetEscape(char c) {
        if (c == 'p' || c == 'P') {
            return property();
        }
        pos++;
        return predefined(c);
    }

    /** A character escape inside a class, where anchors, back references and \R are errors. */
    private int classCodePointEscape() {
        char c = current();
        if (c == 'N') {
            return characterName();
        }
        if (c >= '1' && c <= '9') {
            throw syntaxError("Illegal/unsupported escape sequence", pos);
        }
        return escapedCodePoint();
    }

    // --- Low level ---

    private boolean flagSet(int flag) {
        return (flags & flag) != 0;
    }

    private boolean atEnd() {
        return pos >= src.length();
    }

    private char current() {
        return src.charAt(pos);
    }

    /** The value of an ASCII hex digit, or -1; the JVM accepts no other digits in escapes. */
    private static int hexValue(char c) {
        return c < 0x80 ? Character.digit(c, 16) : -1;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isOctal(char c) {
        return c >= '0' && c <= '7';
    }

    private static boolean isFillerSpace(char c) {
        return c == ' ' || c >= '\t' && c <= '\r';
    }

    /** In COMMENTS mode, skips whitespace and #-comments up to the end of the line. */
    private void skipFiller() {
        if (!flagSet(Pattern.COMMENTS)) {
            return;
        }
        while (!atEnd()) {
            char c = current();
            if (isFillerSpace(c)) {
                pos++;
            } else if (c == '#') {
                while (!atEnd() && !isCommentEnd(current())) {
                    pos++;
                }
            } else {
                return;
            }
        }
    }

    private boolean isCommentEnd(char c) {
        return flagSet(Pattern.UNIX_LINES) ? c == '\n' : RegexCode.isLineTerminator(c);
    }

    /** A syntax error reported one code point before a char index into the expanded pattern. */
    private PatternSyntaxException syntaxErrorBefore(String description, int index) {
        return new PatternSyntaxException(description, pattern, src.codePointCount(0, index) - 1);
    }

    /** A syntax error at a char index into the expanded pattern, reported as a code point index. */
    private PatternSyntaxException syntaxError(String description, int index) {
        return new PatternSyntaxException(description, pattern, src.codePointCount(0, index));
    }
}
