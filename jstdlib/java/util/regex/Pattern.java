package java.util.regex;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Spliterator;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** A compiled regular expression with the syntax and semantics of the JDK's Pattern. */
public final class Pattern implements Serializable {
    private static final long serialVersionUID = 5073258162644648461L;

    public static final int UNIX_LINES = 0x01;
    public static final int CASE_INSENSITIVE = 0x02;
    public static final int COMMENTS = 0x04;
    public static final int MULTILINE = 0x08;
    public static final int LITERAL = 0x10;
    public static final int DOTALL = 0x20;
    public static final int UNICODE_CASE = 0x40;
    public static final int CANON_EQ = 0x80;
    public static final int UNICODE_CHARACTER_CLASS = 0x100;

    private static final int ALL_FLAGS = 0x1FF;

    private final String pattern;
    private final int flags;
    final transient RegexCode code;
    private final transient HashMap<String, Integer> names;

    private Pattern(String pattern, int flags) {
        if ((flags & ~ALL_FLAGS) != 0) {
            throw new IllegalArgumentException("Unknown flag 0x" + Integer.toHexString(flags & ~ALL_FLAGS));
        }
        if ((flags & UNICODE_CHARACTER_CLASS) != 0) {
            flags |= UNICODE_CASE;
        }
        this.pattern = pattern;
        RegexParser parser = new RegexParser(pattern, flags);
        Rx tree = parser.parse();
        this.flags = parser.flags();
        this.names = parser.names();
        this.code = RegexCompiler.compile(tree, parser.groupCount(), parser.anchored(), parser.hasSurrogates(),
                parser.hasWideClasses());
    }

    public static Pattern compile(String regex) {
        return new Pattern(Objects.requireNonNull(regex), 0);
    }

    public static Pattern compile(String regex, int flags) {
        return new Pattern(Objects.requireNonNull(regex), flags);
    }

    public String pattern() {
        return pattern;
    }

    @Override
    public String toString() {
        return pattern;
    }

    public Matcher matcher(CharSequence input) {
        return new Matcher(this, input);
    }

    public int flags() {
        return flags;
    }

    public Map<String, Integer> namedGroups() {
        return Collections.unmodifiableMap(names);
    }

    HashMap<String, Integer> names() {
        return names;
    }

    public static boolean matches(String regex, CharSequence input) {
        return compile(regex).matcher(input).matches();
    }

    public String[] split(CharSequence input, int limit) {
        return pieces(input, limit, false).toArray(new String[0]);
    }

    public String[] split(CharSequence input) {
        return split(input, 0);
    }

    public String[] splitWithDelimiters(CharSequence input, int limit) {
        return pieces(input, limit, true).toArray(new String[0]);
    }

    public Stream<String> splitAsStream(CharSequence input) {
        return Stream.__jrtFromIterator(() -> pieces(input, 0, false).iterator(),
                Spliterator.ORDERED | Spliterator.NONNULL);
    }

    /**
     * The text between matches, and with `delimiters` the matches themselves. A positive limit caps
     * the number of pieces; zero drops trailing empty strings. A zero-length match at the start of
     * the input does not produce an empty leading piece.
     */
    private List<String> pieces(CharSequence input, int limit, boolean delimiters) {
        List<String> out = new ArrayList<>();
        Matcher m = matcher(input);
        int pieceStart = 0;
        int pieces = 0;
        boolean matched = false;
        while ((limit <= 0 || pieces < limit - 1) && m.find()) {
            if (m.end() == 0) {
                continue;
            }
            matched = true;
            out.add(input.subSequence(pieceStart, m.start()).toString());
            if (delimiters) {
                out.add(input.subSequence(m.start(), m.end()).toString());
            }
            pieceStart = m.end();
            pieces++;
        }
        if (!matched) {
            out.clear();
            out.add(input.toString());
            return out;
        }
        out.add(input.subSequence(pieceStart, input.length()).toString());
        if (limit == 0) {
            int size = out.size();
            while (size > 0 && out.get(size - 1).isEmpty()) {
                size--;
            }
            return out.subList(0, size);
        }
        return out;
    }

    public static String quote(String s) {
        if (s.indexOf("\\E") < 0) {
            return "\\Q" + s + "\\E";
        }
        StringBuilder sb = new StringBuilder(s.length() + 16).append("\\Q");
        int from = 0;
        int at;
        while ((at = s.indexOf("\\E", from)) >= 0) {
            sb.append(s, from, at).append("\\E\\\\E\\Q");
            from = at + 2;
        }
        return sb.append(s, from, s.length()).append("\\E").toString();
    }

    public Predicate<String> asPredicate() {
        return s -> matcher(s).find();
    }

    public Predicate<String> asMatchPredicate() {
        return s -> matcher(s).matches();
    }
}
