import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Collectors;

/** java.util.regex semantics that a merely similar engine gets wrong, and the failure messages. */
public class RegexSemantics {
    interface Step {
        Object run() throws Exception;
    }

    static void show(String label, Step step) {
        try {
            Object result = step.run();
            if (result instanceof String[] a) {
                result = Arrays.toString(a);
            }
            System.out.println(label + ": " + result);
        } catch (PatternSyntaxException e) {
            System.out.println(label + ": PSE desc=" + e.getDescription() + " index=" + e.getIndex()
                    + " pattern=" + e.getPattern());
            System.out.println(e.getMessage());
        } catch (Exception e) {
            System.out.println(label + ": " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    /** Every match of the pattern in the input, with each group's span and text. */
    static String all(Pattern p, String input) {
        Matcher m = p.matcher(input);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            sb.append('[').append(m.start()).append(',').append(m.end()).append(' ');
            for (int g = 0; g <= m.groupCount(); g++) {
                if (g > 0) {
                    sb.append(' ');
                }
                sb.append(g).append('=').append(m.group(g) == null ? "null" : "'" + m.group(g) + "'")
                        .append('@').append(m.start(g));
            }
            sb.append(']');
        }
        return sb.length() == 0 ? "none" : sb.toString();
    }

    static String all(String regex, String input) {
        return all(Pattern.compile(regex), input);
    }

    static void find(String regex, String input) {
        show("find /" + regex + "/ in \"" + input + "\"", () -> all(regex, input));
    }

    static void find(String regex, int flags, String input) {
        show("find /" + regex + "/" + flags + " in \"" + input + "\"", () -> all(Pattern.compile(regex, flags), input));
    }

    static void whole(String regex, String input) {
        show("matches /" + regex + "/ \"" + input + "\"", () -> {
            Matcher m = Pattern.compile(regex).matcher(input);
            boolean full = m.matches();
            boolean hitEnd = m.hitEnd();
            Matcher l = Pattern.compile(regex).matcher(input);
            return full + " lookingAt=" + l.lookingAt() + (l.hitEnd() ? "" : "") + " hitEnd=" + hitEnd;
        });
    }

    /** Only the exception's class, because the JVM's message for an implicit null check names private fields. */
    static Object nullPointer(Step step) throws Exception {
        try {
            return step.run();
        } catch (NullPointerException e) {
            return "NullPointerException";
        }
    }

    static void bad(String regex) {
        show("compile /" + regex + "/", () -> Pattern.compile(regex));
    }

    static void bad(String regex, int flags) {
        show("compile /" + regex + "/" + flags, () -> Pattern.compile(regex, flags));
    }

    public static void main(String[] args) {
        classes();
        quantifiers();
        groups();
        lookaround();
        anchors();
        flags();
        unicode();
        reads();
        matcherState();
        matcherReuse();
        replacement();
        strings();
        patternMethods();
        errors();
    }

    static void classes() {
        find("[a-z&&[^aeiou]]+", "hello world");
        find("[a-c[x-z]]", "abxyzd");
        find("[^a-c[x-z]]", "abxyzd");
        find("[a-z&&[def]]", "abcdefg");
        find("[\\w&&\\D]+", "ab12cd_3");
        find("[[:alpha:]]", "a:");
        find("\\d+|\\s+|\\W", "a1 2\t!");
        find("\\h+", "a \t b");
        find("\\v", "a\nb\u000bc ");
        find("\\R", "a\r\nb\nc\rd\u0085");
        find("\\p{Lower}+", "abcDEF");
        find("\\p{Upper}\\p{Alpha}*", "abc Def");
        find("\\p{Punct}", "a,b.c!");
        find("\\p{Alnum}+", "a1-b2");
        find("\\p{XDigit}+", "ffG0");
        find("\\p{Space}", "a b\tc");
        find("\\p{Cntrl}", "a\u0001b");
        find("\\p{Graph}+", "ab c");
        find("\\p{Print}+", "ab\u0001c");
        find("\\p{Blank}", "a b\tc\n");
        find("\\p{ASCII}+", "abéc");
        find("\\p{L}+", "abcé中1");
        find("\\p{Lu}", "aBcÉ");
        find("\\p{IsL}+", "abc1");
        find("\\p{IsAlphabetic}+", "ab1中");
        find("\\p{javaLowerCase}+", "abCD");
        find("\\p{javaWhitespace}", "a b");
        find("\\P{L}+", "ab12cd");
        find("\\p{Nd}", "a1١");
        find("\\p{gc=Lu}", "aB");
        find("\\p{general_category=Ll}+", "aBc");
        find("\\p{IsWhite_Space}", "a b");
        find("\\p{IsWhiteSpace}", "a b");
        find("\\p{IsWhite Space}", "a b");
        find("\\p{Is_Alphabetic}", "a b");
        find("\\p{IsAlpha_betic}", "a b");
        find("\\p{IsNoncharacterCode_Point}", "a b");
        find("\\p{IsDigit}", "a1");
        find("\\p{IsEmoji}", "a😀");
        find("[\\p{L}&&[^a-z]]+", "abCDé");
        find("[a-\\u0063]", "abcd");
        find("\\0101\\x41\\u0041\\x{41}", "AAAA");
        find("\\t\\n\\r\\f\\a\\e", "\t\n\r\f\u0007\u001b");
        find("\\cA", "\u0001");
        find(".", "a\nb\r\u0085 c");
        find("[.]", "a.b");
        find("\\Q.*\\E+", ".*.*x");
        find("[\\Q]\\E]", "a]b");
    }

    static void quantifiers() {
        find("a*", "baaa");
        find("a*?b", "aaab");
        find("a*+a", "aaaa");
        find("a++b", "aaab");
        find("a?+a", "a");
        find("(ab){2,3}", "abababab");
        find("(ab){2,}?", "ababab");
        find("x{2}", "xxxxx");
        find("a{0}b", "ab");
        find("(a|b)*?c", "ababc");
        find("(?:a|ab)(?:c|bcd)(d*)", "abcd");
        find("(a|ab)(c|bcd)(d*)", "abcd");
        find("(a*)*b", "aaab");
        find("(a*)+", "b");
        find("(a?)+?b", "aab");
        find("(x|xy)+z", "xyxz");
        find("[ab]{2,4}+b", "aaab");
        find(".*foo", "xfooyfoo");
        find(".*?foo", "xfooyfoo");
        find(".*+foo", "xfooyfoo");
        find("(?:(a)|b)+", "ab");
        find("(?:(a)|(b))+", "ab");
        find("(a)|b", "b");
        find("((a)|b)+", "ab");
        find("(a){0,2}", "aaa");
    }

    static void groups() {
        find("(\\w)\\1", "hello bookkeeper");
        find("(?<word>\\w+) \\k<word>", "the the cat cat dog");
        find("(a)(?:b)(c)", "abc");
        find("(?>a|ab)c", "abc");
        find("(?>a+)b", "aaab");
        find("(a)?b\\1", "b");
        find("(a)|\\1b", "b");
        find("(?i)(a)\\1", "aA");
        find("(a)(b)(c)(d)(e)(f)(g)(h)(i)(j)\\10", "abcdefghijj");
        find("(a)\\11", "aa1");
        show("named group", () -> {
            Matcher m = Pattern.compile("(?<year>\\d{4})-(?<month>\\d\\d)").matcher("on 2024-05!");
            m.find();
            return m.group("year") + " " + m.start("month") + " " + m.end("month") + " " + m.groupCount()
                    + " " + new java.util.TreeMap<>(m.namedGroups());
        });
        show("unknown name", () -> {
            Matcher m = Pattern.compile("(?<a>x)").matcher("x");
            m.find();
            return m.group("b");
        });
        show("group out of range", () -> {
            Matcher m = Pattern.compile("(x)").matcher("x");
            m.find();
            return m.group(2);
        });
        show("negative group", () -> {
            Matcher m = Pattern.compile("(x)").matcher("x");
            m.find();
            return m.start(-1);
        });
        show("no match yet", () -> Pattern.compile("x").matcher("x").group());
        show("name before match", () -> Pattern.compile("(?<a>x)").matcher("x").group("b"));
        show("match result name", () -> {
            Matcher m = Pattern.compile("(?<a>x)(?<b>y)?").matcher("x");
            m.find();
            MatchResult r = m.toMatchResult();
            return r.group("a") + " " + r.start("a") + " " + r.group("b") + " " + new java.util.TreeMap<>(r.namedGroups());
        });
        show("after failed find", () -> {
            Matcher m = Pattern.compile("y").matcher("x");
            m.find();
            return m.start();
        });
    }

    static void lookaround() {
        find("foo(?=bar)", "foobar foobaz");
        find("foo(?!bar)", "foobar foobaz");
        find("(?<=\\$)\\d+", "cost $42 or 7");
        find("(?<!\\$)\\b\\d+", "cost $42 or 7");
        find("(?<=a|bc)d", "ad bcd cd");
        find("(?<=a{1,3})b", "aab b");
        find("(?=(\\w+))\\w", "ab");
        find("(?<=(a))b", "ab");
        find("\\b(?=\\w*z)\\w+", "foo fizz buzz");
        find("(?<=^|,)[^,]*", "a,,b");
    }

    static void anchors() {
        find("^a", "a\na");
        find("a$", "a\na\n");
        find("\\Aa", "aa");
        find("a\\Z", "a\na\n");
        find("a\\z", "a\na\n");
        find("\\bab\\b", "ab abc cab ab");
        find("\\Bb\\B", "abc b");
        find("\\Ga", "aab");
        find("$", "a\n");
        find("^", "");
        find("(?m)^", "a\nb\n");
        find("(?m)$", "a\nb\n");
        find("(?m)^b$", "a\r\nb\r\nc");
        find("(?d)(?m)^b$", "a\r\nb\r\nc");
        find("\\b", "a b");
    }

    static void flags() {
        find("abc", Pattern.CASE_INSENSITIVE, "xABCx");
        find("é", Pattern.CASE_INSENSITIVE, "É");
        find("é", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE, "É");
        find("(?iu)σ", "Σς");
        find("(?i)k", "K");
        find("(?iu)k", "K");
        find("a.b", Pattern.DOTALL, "a\nb");
        find("(?s)a.b", "a\nb");
        find("a.b", Pattern.UNIX_LINES, "a\rb a\nb");
        find("a b # comment\n c", Pattern.COMMENTS, "abc");
        find("(?x) a [ ] b", "a b");
        find("(?x)a\\ b", "a b");
        find("a.c", Pattern.LITERAL, "abc a.c");
        find("a.c", Pattern.LITERAL | Pattern.CASE_INSENSITIVE, "A.C");
        find("(?i:a)b", "ABAb");
        find("a(?i)b|c", "aB C");
        find("(?i)a(?-i)b", "AB Ab");
        find("\\w+", Pattern.UNICODE_CHARACTER_CLASS, "héllo wörld");
        find("\\w+", "héllo");
        find("\\d", Pattern.UNICODE_CHARACTER_CLASS, "1١");
        find("\\b\\w", Pattern.UNICODE_CHARACTER_CLASS, "été");
        find("\\p{Lower}", Pattern.UNICODE_CHARACTER_CLASS, "aéB");
        find("[a-z]", Pattern.CASE_INSENSITIVE, "AbZ");
        find("[^a]", Pattern.CASE_INSENSITIVE, "aAb");
        find("\\p{Lower}", Pattern.CASE_INSENSITIVE, "aB");
        show("flags()", () -> Pattern.compile("(?i)a", Pattern.MULTILINE).flags());
        show("toString", () -> Pattern.compile("a+b", Pattern.CASE_INSENSITIVE).toString());
    }

    /** How one read ends, for literals in either case and for code points at a region's limit. */
    static String probe(String regex, String input, int end) {
        Matcher m = Pattern.compile(regex).matcher(input).region(0, end);
        boolean looking = m.lookingAt();
        String state = looking + (looking ? "@" + m.end() : "") + " " + m.hitEnd() + " " + m.requireEnd();
        boolean found = m.reset().region(0, end).find();
        return state + " / " + found + (found ? "@" + m.start() : "") + " " + m.hitEnd();
    }

    static void reads() {
        find("(?i)az", "@[`{AZaz aZ Az");
        find("(?i)k+i", "kKi KKI \u212Ai k\u0130 k\u0131");
        find("(?i)a-z", "A-Z a-z A\rZ");
        for (String regex : new String[] {"ab", "(?i)ab", "(?i)a.", "a.", ".", "..", "[^x]", "x\\x{1F600}",
                "(?i)x\\x{1F600}", "\\uD83D", "(?i)x\\b", "a*", "a+b", ".*", ".+b", "[^x]{2,}x",
                "x\\x{1F600}+", "x*\\x{1F600}{2,}", "\\uD83D*", ".*\\uDE00", "(?s).{1,}+"}) {
            for (String input : new String[] {"", "A", "a", "ab", "xa", "x\uD83D\uDE00", "a\uD83D", "x\uD83Db",
                    "aaab", "x😀😀x", "ab\uDE00\uD83Dx"}) {
                for (int end = Math.max(0, input.length() - 1); end <= input.length(); end++) {
                    String at = regex + " in " + input.chars().boxed().map(Integer::toHexString)
                            .collect(Collectors.joining(",")) + " to " + end;
                    int limit = end;
                    show(at, () -> probe(regex, input, limit));
                }
            }
        }
    }

    static void unicode() {
        find(".", "a😀b");
        find("\\x{1F600}", "a😀b");
        find("[\\x{1F600}-\\x{1F64F}]+", "x😀🙏y");
        find("[^a]", "😀");
        find("\uD83D", "😀\uD83D");
        find("\uDE00", "😀\uDE00");
        find("\\uD83D\\uDE00", "😀");
        whole("..", "😀");
        whole(".", "😀");
        find("(?i)İ", "iİi");
        find("(?iu)ß", "SSßẞ");
    }

    /** After usePattern the match keeps its bounds, and no group, 0 included, holds anything. */
    static void usePatternState() {
        for (String second : new String[] {"ab", "(ab)", "(?<n>a)(b)", "q"}) {
            show("usePattern " + second, () -> {
                Matcher m = Pattern.compile("(a)(b)").matcher("xxabab-ab");
                m.find();
                m.usePattern(Pattern.compile(second));
                String state = m.hasMatch() + " " + m.start() + " " + m.end() + " " + m.group() + " " + m.group(0) + " "
                        + m.start(0) + " " + m.end(0) + " " + m.groupCount();
                m.usePattern(Pattern.compile(second));
                state += " | " + m.start() + " " + m.end() + " " + m.group();
                StringBuilder out = new StringBuilder();
                m.appendReplacement(out, "<$0>");
                state += " | " + out + " " + m.find();
                if (m.hasMatch()) {
                    state += " " + m.start() + " " + m.group();
                }
                m.appendTail(out);
                return state + " " + out;
            });
        }
    }

    static void matcherState() {
        usePatternState();
        whole("a+", "aaa");
        whole("a+", "aab");
        whole("a+b", "aa");
        whole("abc", "ab");
        whole("a|ab", "ab");
        whole("(a|ab)$", "ab");
        show("region", () -> {
            Matcher m = Pattern.compile("^b+$").matcher("abbbc");
            m.region(1, 4);
            boolean f = m.find();
            return f + " " + m.start() + " " + m.end() + " " + m.regionStart() + " " + m.regionEnd()
                    + " " + m.hasAnchoringBounds() + " " + m.hasTransparentBounds();
        });
        show("region no anchoring", () -> {
            Matcher m = Pattern.compile("^b+$").matcher("abbbc").region(1, 4).useAnchoringBounds(false);
            return m.find();
        });
        show("region opaque lookbehind", () -> {
            Matcher m = Pattern.compile("(?<=a)b").matcher("abbbc").region(1, 4);
            boolean opaque = m.find();
            m.reset().region(1, 4).useTransparentBounds(true);
            return opaque + " " + m.find();
        });
        show("region bad", () -> Pattern.compile("a").matcher("abc").region(2, 1));
        show("region bad start", () -> Pattern.compile("a").matcher("abc").region(-1, 2));
        show("region bad end", () -> Pattern.compile("a").matcher("abc").region(0, 9));
        show("region both bad", () -> Pattern.compile("a").matcher("abc").region(5, 9));
        show("requireEnd", () -> {
            Matcher m = Pattern.compile("a$").matcher("a");
            m.find();
            Matcher n = Pattern.compile("a").matcher("a");
            n.find();
            return m.requireEnd() + " " + n.requireEnd() + " " + m.hitEnd() + " " + n.hitEnd();
        });
        show("hitEnd find", () -> {
            Matcher m = Pattern.compile("ab").matcher("xa");
            boolean f = m.find();
            Matcher n = Pattern.compile("ab").matcher("xay");
            boolean g = n.find();
            return f + " " + m.hitEnd() + " " + g + " " + n.hitEnd();
        });
        show("find(int)", () -> {
            Matcher m = Pattern.compile("\\d").matcher("1a2b3");
            return m.find(2) + " " + m.start() + " " + m.find() + " " + m.start();
        });
        show("find(int) bad", () -> Pattern.compile("a").matcher("abc").find(4));
        show("empty matches advance", () -> {
            Matcher m = Pattern.compile("x*").matcher("axb");
            List<String> out = new ArrayList<>();
            while (m.find()) {
                out.add(m.start() + "-" + m.end());
            }
            return out;
        });
        show("usePattern", () -> {
            Matcher m = Pattern.compile("a").matcher("aXbX");
            m.find();
            m.usePattern(Pattern.compile("X"));
            m.find();
            return m.start() + " " + m.group();
        });
        show("reset input", () -> {
            Matcher m = Pattern.compile("\\d+").matcher("a1");
            m.find();
            m.reset("22b");
            m.find();
            return m.group() + " " + m.pattern();
        });
        show("toMatchResult", () -> {
            Matcher m = Pattern.compile("(b)(c)?").matcher("abd");
            m.find();
            MatchResult r = m.toMatchResult();
            m.find();
            return r.group() + " " + r.start(1) + " " + r.group(2) + " " + r.end() + " " + r.groupCount()
                    + " " + r.hasMatch();
        });
        show("results", () -> Pattern.compile("\\d+").matcher("a1b22c333").results()
                .map(r -> r.group() + "@" + r.start()).collect(Collectors.toList()));
        show("lookingAt then find", () -> {
            Matcher m = Pattern.compile("a").matcher("aba");
            return m.lookingAt() + " " + m.find() + " " + m.start();
        });
        show("matcher toString", () -> {
            Matcher m = Pattern.compile("b").matcher("abc");
            m.find();
            return m.toString();
        });
        show("hasMatch", () -> {
            Matcher m = Pattern.compile("b").matcher("abc");
            boolean before = m.hasMatch();
            m.find();
            return before + " " + m.hasMatch();
        });
    }

    static String groups(MatchResult m) {
        if (!m.hasMatch()) {
            return "none";
        }
        StringBuilder sb = new StringBuilder();
        for (int g = 0; g <= m.groupCount(); g++) {
            sb.append(m.start(g)).append('-').append(m.end(g)).append('=').append(m.group(g)).append(' ');
        }
        return sb.toString().trim();
    }

    /** A matcher keeps what it allocates between matches, and no match may show in another. */
    static void matcherReuse() {
        show("interleaved matchers", () -> {
            Pattern p = Pattern.compile("(\\d+)-(\\d+)");
            Matcher a = p.matcher("1-2 30-40");
            Matcher b = p.matcher("500-600 7-8");
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < 2; i++) {
                a.find();
                b.find();
                out.append(groups(a)).append(" / ").append(groups(b)).append("; ");
            }
            return out;
        });
        show("fail between matches", () -> {
            Matcher m = Pattern.compile("(a)(b)?").matcher("ab");
            StringBuilder out = new StringBuilder();
            m.matches();
            out.append(groups(m));
            MatchResult first = m.toMatchResult();
            out.append(" | ").append(m.reset("zz").matches()).append(' ').append(groups(m));
            try {
                m.group(1);
            } catch (IllegalStateException e) {
                out.append(' ').append(e.getMessage());
            }
            m.reset("xxa").find();
            out.append(" | ").append(groups(m)).append(" | ").append(groups(first));
            return out;
        });
        show("usePattern group counts", () -> {
            Matcher m = Pattern.compile("(a)").matcher("abcabcabc");
            StringBuilder out = new StringBuilder();
            for (String regex : new String[] {"(a)", "(a)(b)(c)", "b", "(?:x|(c))"}) {
                m.usePattern(Pattern.compile(regex));
                m.find();
                out.append(groups(m)).append("; ");
            }
            return out;
        });
        show("input changes", () -> {
            StringBuilder input = new StringBuilder("aaa1");
            Matcher m = Pattern.compile("(a+)(\\d)").matcher(input);
            m.find();
            String first = groups(m);
            input.setLength(0);
            input.append("a2 aa3");
            m.reset();
            m.find();
            String second = groups(m);
            m.find();
            return first + " | " + second + " | " + groups(m);
        });
        show("region then reset", () -> {
            Matcher m = Pattern.compile("(\\w)(\\w)?").matcher("abc");
            m.region(2, 3).find();
            String inside = groups(m);
            m.reset().find();
            return inside + " | " + groups(m);
        });
        show("deep then shallow", () -> {
            // The JVM recurses once per iteration here. Interpreted, on its default 1 MB stack, it
            // overflows above about 440 iterations, so 50 leaves it a ninefold margin.
            Matcher m = Pattern.compile("(?:(a)|(b))*?c").matcher("ab".repeat(50) + "c");
            m.matches();
            String deep = m.end() + " " + m.group(1) + " " + m.group(2) + " " + m.start(2);
            m.reset("bac").matches();
            String shallow = groups(m);
            m.reset("aaaa").matches();
            return deep + " | " + shallow + " | " + groups(m);
        });
    }

    static void replacement() {
        show("replaceAll groups", () -> Pattern.compile("(\\w+)@(\\w+)").matcher("a@b c@d").replaceAll("$2 at $1"));
        show("replaceAll named", () -> Pattern.compile("(?<u>\\w+)@").matcher("x@ y@").replaceAll("<${u}>"));
        show("replaceAll escaped", () -> Pattern.compile("a").matcher("aba").replaceAll("\\$1\\\\"));
        show("replaceAll function", () -> Pattern.compile("\\d+").matcher("a1b22").replaceAll(r -> "<" + r.group().length() + ">"));
        show("replaceFirst", () -> Pattern.compile("o").matcher("foo").replaceFirst("0"));
        show("replaceFirst function", () -> Pattern.compile("o").matcher("foo").replaceFirst(r -> "[" + r.start() + "]"));
        show("empty pattern replace", () -> "abc".replaceAll("", "-"));
        show("x* replace", () -> "abc".replaceAll("x*", "-"));
        show("dollar ten", () -> Pattern.compile("(a)").matcher("a").replaceAll("$10"));
        show("missing group", () -> Pattern.compile("(a)").matcher("a").replaceAll("$2"));
        show("missing name", () -> Pattern.compile("(a)").matcher("a").replaceAll("${b}"));
        show("bad name", () -> Pattern.compile("(a)").matcher("a").replaceAll("${1}"));
        show("unclosed name", () -> Pattern.compile("(a)").matcher("a").replaceAll("${a"));
        show("trailing backslash", () -> Pattern.compile("a").matcher("a").replaceAll("x\\"));
        show("lone dollar", () -> Pattern.compile("a").matcher("a").replaceAll("x$"));
        show("dollar letter", () -> Pattern.compile("a").matcher("a").replaceAll("$x"));
        show("appendReplacement", () -> {
            Matcher m = Pattern.compile("cat").matcher("one cat two cats");
            StringBuilder sb = new StringBuilder();
            while (m.find()) {
                m.appendReplacement(sb, "dog");
            }
            m.appendTail(sb);
            StringBuffer buf = new StringBuffer();
            Matcher n = Pattern.compile("(o)").matcher("foo");
            n.find();
            n.appendReplacement(buf, "[$1]");
            n.appendTail(buf);
            return sb + " " + buf;
        });
        show("appendReplacement no match", () -> Pattern.compile("x").matcher("a").appendReplacement(new StringBuilder(), "y"));
        show("quoteReplacement", () -> Matcher.quoteReplacement("a$b\\c") + " " + "x".replaceAll("x", Matcher.quoteReplacement("$1\\")));
        show("replace null", () -> {
            try {
                return Pattern.compile("a").matcher("a").replaceAll((String) null);
            } catch (NullPointerException e) {
                return "NullPointerException";
            }
        });
        show("empty name", () -> Pattern.compile("(a)").matcher("a").replaceAll("${}"));
        show("name with dash", () -> Pattern.compile("(?<a>a)").matcher("a").replaceAll("${a-b}"));
        show("unmatched group", () -> Pattern.compile("(a)|b").matcher("ab").replaceAll("[$1]"));
        show("no match keeps input", () -> Pattern.compile("z").matcher("abc").replaceAll("$9"));
    }

    static void strings() {
        show("split", () -> "a1b22c333".split("\\d+"));
        show("split limit 2", () -> "a,b,c,d".split(",", 2));
        show("split limit -1", () -> "a,b,,".split(",", -1));
        show("split limit 0", () -> "a,b,,".split(","));
        show("split leading", () -> ",a,b".split(","));
        show("split zero width", () -> "abc".split(""));
        show("split lookahead", () -> "HelloWorldFoo".split("(?=[A-Z])"));
        show("split all delimiters", () -> ",,,".split(","));
        show("split empty input", () -> "".split(","));
        show("split pipe", () -> "a|b|c".split("\\|"));
        show("split dot", () -> "a.b.c".split("."));
        show("split dot escaped", () -> "a.b.c".split("\\."));
        show("split two chars", () -> "a::b::c".split("::"));
        show("split whitespace", () -> "  a  b c ".split("\\s+"));
        show("split surrogate", () -> "a😀b😀c".split("😀"));
        show("split high surrogate", () -> "😀".split("\uD83D"));
        show("split with delimiters", () -> "a1b22c".splitWithDelimiters("\\d+", 0));
        show("split with delimiters limit", () -> "a1b22c3".splitWithDelimiters("\\d", 2));
        show("matches", () -> "abc".matches("a.c") + " " + "abcd".matches("a.c") + " " + "".matches("a*"));
        show("replaceAll", () -> "a.b.c".replaceAll("\\.", "/") + " " + "aaa".replaceAll("a*", "X"));
        show("replaceFirst", () -> "a.b.c".replaceFirst("\\.", "/"));
        show("replaceAll groups", () -> "John Smith".replaceAll("(\\w+) (\\w+)", "$2, $1"));
        show("replace literal", () -> "a.b".replace(".", "$1"));
        show("Pattern.split", () -> Pattern.compile(",").split("a,b,,", 0));
        show("Pattern.split limit", () -> Pattern.compile(",").split("a,b,,c", 3));
        show("splitAsStream", () -> Pattern.compile(",").splitAsStream("a,b,,").collect(Collectors.toList()));
        show("splitAsStream empty", () -> Pattern.compile(",").splitAsStream("").collect(Collectors.toList()));
        show("splitAsStream zero width", () -> Pattern.compile("").splitAsStream("ab").collect(Collectors.toList()));
    }

    static void patternMethods() {
        show("quote", () -> Pattern.quote("a.b\\E*c") + " " + "xa.b\\E*cx".replaceAll(Pattern.quote("a.b\\E*c"), "!"));
        show("Pattern.matches", () -> Pattern.matches("\\d+", "123") + " " + Pattern.matches("\\d+", "12a"));
        show("asPredicate", () -> Pattern.compile("\\d").asPredicate().test("a1"));
        show("asMatchPredicate", () -> Pattern.compile("\\d").asMatchPredicate().test("a1")
                + " " + Pattern.compile("\\d").asMatchPredicate().test("1"));
        show("pattern()", () -> Pattern.compile("a|b").pattern());
        show("null regex", () -> nullPointer(() -> Pattern.compile(null)));
        show("null input", () -> nullPointer(() -> Pattern.compile("a").matcher(null)));
        show("bad flag", () -> Pattern.compile("a", 0x10000));
        show("namedGroups", () -> new java.util.TreeMap<>(Pattern.compile("(?<a>x)(y)(?<b>z)").namedGroups()));
        show("group count", () -> Pattern.compile("(a)(?:b)((c)|d)").matcher("").groupCount());
        show("long alternation", () -> {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 200; i++) {
                sb.append(i == 0 ? "" : "|").append("w").append(i);
            }
            return all(sb.toString(), "x w150 w7 w199");
        });
        show("long input", () -> {
            String s = "ab".repeat(5000) + "c";
            Matcher m = Pattern.compile("(?:ab)*c").matcher(s);
            return m.matches() + " " + "x".repeat(20000).matches("x*") + " " + "y".repeat(20000).replaceAll("y", "").length();
        });
    }

    static void errors() {
        bad("(");
        bad(")");
        bad("a)b");
        bad("[");
        bad("[a");
        bad("[]");
        bad("[^]");
        bad("a{");
        bad("a{2");
        bad("a{2,1}");
        bad("a{,2}");
        bad("{2}");
        bad("*a");
        bad("+");
        bad("?");
        bad("a**");
        bad("a*?+");
        bad("\\");
        bad("a\\");
        bad("[z-a]");
        bad("[a-\\d]");
        bad("\\p{Foo}");
        bad("\\p");
        bad("\\pL\\p{");
        bad("\\x{110000}");
        bad("\\xG");
        bad("\\u12");
        bad("\\08");
        bad("\\c");
        bad("\\k<x>");
        bad("\\k");
        bad("(?<n>a)(?<n>b)");
        bad("(?<1a>x)");
        bad("(?<a");
        bad("(?z)");
        bad("(?");
        bad("(?<=a+)b");
        bad("(?<=a*)b");
        bad("\\2(a)");
        bad("\\y");
        bad("(?i");
        bad("a{99999999999}");
        bad("[a&&");
        bad("x{2}{3}");
        bad("\\Qabc");
        bad("(a))");
        bad("ab(c", Pattern.COMMENTS);
        bad("((a)", Pattern.CASE_INSENSITIVE);
        bad("multi\nline(");
        show("ok after bad", () -> all("a(b)", "ab"));
    }
}
