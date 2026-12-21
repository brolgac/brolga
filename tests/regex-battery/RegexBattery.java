import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads regex cases from standard input and prints everything observable about each one. The same
 * program runs on the JVM and as a native binary, and the two outputs must be identical.
 *
 * <p>A case is one line: {@code flags TAB pattern TAB input}, where pattern and input use the
 * escapes {@code \\uXXXX}, {@code \\t}, {@code \\n}, {@code \\r} and {@code \\\\}.
 */
public class RegexBattery {
    private static final String[] REPLACEMENTS = {"[$0]", "<$1>", "${n}-\\$", "$2$1x", "a$", "\\"};

    public static void main(String[] args) throws IOException {
        BufferedReader in =
                new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        StringBuilder out = new StringBuilder();
        int n = 0;
        for (String line = in.readLine(); line != null; line = in.readLine()) {
            n++;
            int t1 = line.indexOf('\t');
            int t2 = line.indexOf('\t', t1 + 1);
            int flags = Integer.parseInt(line.substring(0, t1));
            String pattern = decode(line.substring(t1 + 1, t2));
            String input = decode(line.substring(t2 + 1));
            out.setLength(0);
            out.append('#').append(n).append(' ');
            runCase(out, flags, pattern, input);
            System.out.println(out);
        }
    }

    private static void runCase(StringBuilder out, int flags, String pattern, String input) {
        Pattern p;
        try {
            p = Pattern.compile(pattern, flags);
        } catch (RuntimeException e) {
            fail(out, "compile", e);
            return;
        }
        out.append("flags=").append(p.flags());
        out.append(" str=");
        encode(out, p.toString());

        Matcher m = p.matcher(input);
        out.append(" groups=").append(m.groupCount());

        out.append(" | find:");
        try {
            int guard = 0;
            while (m.find() && guard++ < 64) {
                describe(out, m);
            }
            out.append(" end hit=").append(m.hitEnd()).append(" req=").append(m.requireEnd());
        } catch (RuntimeException e) {
            fail(out, "find", e);
        }

        out.append(" | matches:");
        try {
            m.reset();
            if (m.matches()) {
                describe(out, m);
            }
            out.append(" hit=").append(m.hitEnd()).append(" req=").append(m.requireEnd());
        } catch (RuntimeException e) {
            fail(out, "matches", e);
        }

        out.append(" | lookingAt:");
        try {
            m.reset();
            if (m.lookingAt()) {
                describe(out, m);
            }
            out.append(" hit=").append(m.hitEnd());
        } catch (RuntimeException e) {
            fail(out, "lookingAt", e);
        }

        if (input.length() >= 2) {
            for (int mode = 0; mode < 4; mode++) {
                out.append(" | region").append(mode).append(':');
                try {
                    m.reset();
                    m.region(1, input.length() - 1);
                    m.useAnchoringBounds((mode & 1) == 0);
                    m.useTransparentBounds((mode & 2) != 0);
                    int guard = 0;
                    while (m.find() && guard++ < 64) {
                        describe(out, m);
                    }
                    out.append(" hit=").append(m.hitEnd());
                } catch (RuntimeException e) {
                    fail(out, "region", e);
                }
            }
            out.append(" | find(int):");
            try {
                m.reset();
                if (m.find(1)) {
                    describe(out, m);
                }
            } catch (RuntimeException e) {
                fail(out, "findAt", e);
            }
        }

        for (String replacement : REPLACEMENTS) {
            out.append(" | all:");
            try {
                encode(out, p.matcher(input).replaceAll(replacement));
            } catch (RuntimeException e) {
                fail(out, "replaceAll", e);
            }
        }
        out.append(" | first:");
        try {
            encode(out, p.matcher(input).replaceFirst("<$0>"));
        } catch (RuntimeException e) {
            fail(out, "replaceFirst", e);
        }

        out.append(" | append:");
        try {
            Matcher a = p.matcher(input);
            StringBuilder sb = new StringBuilder();
            int guard = 0;
            while (a.find() && guard++ < 64) {
                a.appendReplacement(sb, "{$0}");
            }
            a.appendTail(sb);
            encode(out, sb.toString());
        } catch (RuntimeException e) {
            fail(out, "append", e);
        }

        int[] limits = {-1, 0, 1, 2};
        for (int limit : limits) {
            out.append(" | split").append(limit).append(':');
            try {
                String[] parts = p.split(input, limit);
                out.append(parts.length);
                for (String part : parts) {
                    out.append(',');
                    encode(out, part);
                }
            } catch (RuntimeException e) {
                fail(out, "split", e);
            }
        }

        out.append(" | named:");
        try {
            Matcher g = p.matcher(input);
            if (g.find()) {
                String v = g.group("n");
                out.append(g.start("n")).append('-').append(g.end("n")).append('=');
                if (v == null) {
                    out.append("null");
                } else {
                    encode(out, v);
                }
            }
        } catch (RuntimeException e) {
            fail(out, "named", e);
        }

        out.append(" | string:");
        try {
            out.append(input.matches(pattern)).append(',');
            encode(out, input.replaceAll(pattern, "_"));
            out.append(',').append(input.split(pattern).length);
        } catch (RuntimeException e) {
            fail(out, "string", e);
        }
    }

    private static void describe(StringBuilder out, Matcher m) {
        out.append(" [").append(m.start()).append(',').append(m.end());
        for (int g = 1; g <= m.groupCount(); g++) {
            out.append(' ').append(m.start(g)).append(',').append(m.end(g));
            String v = m.group(g);
            if (v != null && v.length() != m.end(g) - m.start(g)) {
                out.append("!len");
            }
        }
        out.append(']');
    }

    private static void fail(StringBuilder out, String what, RuntimeException e) {
        out.append(" !").append(what).append(' ').append(e.getClass().getName()).append(": ");
        String message = e.getMessage();
        if (message == null) {
            out.append("null");
        } else {
            encode(out, message);
        }
    }

    private static void encode(StringBuilder out, String s) {
        out.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x20 && c < 0x7f && c != '"' && c != '\\') {
                out.append(c);
            } else {
                out.append("\\u");
                String hex = Integer.toHexString(c);
                for (int pad = hex.length(); pad < 4; pad++) {
                    out.append('0');
                }
                out.append(hex);
            }
        }
        out.append('"');
    }

    private static String decode(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\') {
                sb.append(c);
                continue;
            }
            char e = s.charAt(++i);
            if (e == 'u') {
                sb.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                i += 4;
            } else if (e == 't') {
                sb.append('\t');
            } else if (e == 'n') {
                sb.append('\n');
            } else if (e == 'r') {
                sb.append('\r');
            } else {
                sb.append(e);
            }
        }
        return sb.toString();
    }
}
