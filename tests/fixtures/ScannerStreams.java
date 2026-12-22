import java.io.IOException;
import java.nio.CharBuffer;
import java.util.Iterator;
import java.util.Scanner;
import java.util.Spliterator;
import java.util.regex.MatchResult;
import java.util.stream.Stream;

/** tokens() and findAll() while the scanner is used, closed or failing, and toString(). */
public class ScannerStreams {
    interface Op {
        Object run() throws Exception;
    }

    static void probe(String label, Op op) {
        String result;
        try {
            Object o = op.run();
            result = o instanceof Scanner ? "scanner" : String.valueOf(o);
        } catch (Exception e) {
            result = e.getClass().getName() + ": " + e.getMessage();
        }
        System.out.println(label + " -> " + result);
    }

    /** A source that returns its pieces one per read and can fail at the end. */
    static final class Pieces implements Readable, AutoCloseable, java.io.Closeable {
        private final String[] pieces;
        private int next;
        private final boolean fail;
        private final boolean failClose;

        Pieces(boolean fail, boolean failClose, String... pieces) {
            this.fail = fail;
            this.failClose = failClose;
            this.pieces = pieces;
        }

        @Override
        public int read(CharBuffer cb) throws IOException {
            System.out.println("    read " + next);
            if (next == pieces.length) {
                if (fail) {
                    throw new IOException("boom");
                }
                return -1;
            }
            String p = pieces[next++];
            cb.put(p);
            return p.length();
        }

        @Override
        public void close() throws IOException {
            System.out.println("    close");
            if (failClose) {
                throw new IOException("close failed");
            }
        }
    }

    static String text(Stream<MatchResult> s) {
        return s.map(MatchResult::group).toList().toString();
    }

    public static void main(String[] args) throws Exception {
        probe("tokens created then next", () -> {
            Scanner s = new Scanner("a b c d");
            Stream<String> t = s.tokens();
            String first = s.next();
            return first + " " + t.toList();
        });
        probe("findAll created then next", () -> {
            Scanner s = new Scanner("a b c d");
            Stream<MatchResult> t = s.findAll("\\w");
            String first = s.next();
            return first + " " + text(t);
        });
        probe("tokens created then settings", () -> {
            Scanner s = new Scanner("a,b,c");
            Stream<String> t = s.tokens();
            s.useDelimiter(",");
            return t.toList();
        });
        probe("next during tokens", () -> {
            Scanner s = new Scanner("a b c d");
            StringBuilder b = new StringBuilder();
            s.tokens().forEach(x -> {
                b.append(x);
                s.next();
            });
            return b;
        });
        probe("hasNext during tokens", () -> {
            Scanner s = new Scanner("a b c d");
            StringBuilder b = new StringBuilder();
            s.tokens().forEach(x -> {
                b.append(x);
                s.hasNext();
            });
            return b;
        });
        probe("next during findAll", () -> {
            Scanner s = new Scanner("a b c d");
            StringBuilder b = new StringBuilder();
            s.findAll("\\w").forEach(x -> {
                b.append(x.group());
                s.next();
            });
            return b;
        });
        for (String call : new String[] {"match", "delimiter", "useDelimiter", "locale", "useLocale", "radix",
                "useRadix", "reset", "toString", "ioException", "hasNextLine", "findInLine", "skip", "hasNextInt",
                "useRadix16", "useLocaleRoot", "useLocaleEqual", "close"}) {
            for (String kind : new String[] {"tokens", "findAll"}) {
                probe(call + " during " + kind, () -> {
                    Scanner s = new Scanner("a b c d");
                    StringBuilder b = new StringBuilder();
                    Stream<?> st = kind.equals("tokens") ? s.tokens() : s.findAll("\\w");
                    st.forEach(x -> {
                        b.append(x instanceof MatchResult m ? m.group() : x);
                        switch (call) {
                            case "match" -> {
                                try {
                                    b.append("=" + s.match().group());
                                } catch (IllegalStateException e) {
                                    b.append("=none");
                                }
                            }
                            case "delimiter" -> s.delimiter();
                            case "useDelimiter" -> s.useDelimiter(" ");
                            case "locale" -> s.locale();
                            case "useLocale" -> s.useLocale(java.util.Locale.US);
                            case "radix" -> s.radix();
                            case "useRadix" -> s.useRadix(10);
                            case "useRadix16" -> s.useRadix(16);
                            case "useLocaleRoot" -> s.useLocale(java.util.Locale.ROOT);
                            case "useLocaleEqual" -> s.useLocale(java.util.Locale.of("en", "US"));
                            case "reset" -> s.reset();
                            case "toString" -> s.toString();
                            case "ioException" -> s.ioException();
                            case "hasNextLine" -> s.hasNextLine();
                            case "findInLine" -> s.findInLine("zz");
                            case "skip" -> s.skip("");
                            case "hasNextInt" -> s.hasNextInt();
                            default -> s.close();
                        }
                    });
                    return b;
                });
            }
        }
        probe("close before terminal tokens", () -> {
            Scanner s = new Scanner("a b");
            Stream<String> t = s.tokens();
            s.close();
            return t.toList();
        });
        probe("close before terminal findAll", () -> {
            Scanner s = new Scanner("a b");
            Stream<MatchResult> t = s.findAll("a");
            s.close();
            return text(t);
        });
        probe("stream close closes scanner tokens", () -> {
            Scanner s = new Scanner(new Pieces(false, false, "a"));
            s.tokens().close();
            s.hasNext();
            return "open";
        });
        probe("stream close closes scanner findAll", () -> {
            Scanner s = new Scanner(new Pieces(false, false, "a"));
            s.findAll("a").close();
            s.hasNext();
            return "open";
        });
        probe("stream close failing", () -> {
            Scanner s = new Scanner(new Pieces(false, true, "a"));
            s.tokens().close();
            return s.ioException();
        });
        probe("tokens twice", () -> {
            Scanner s = new Scanner("a b c");
            Iterator<String> a = s.tokens().iterator();
            Iterator<String> b = s.tokens().iterator();
            return a.next() + b.next() + a.next();
        });
        probe("after tokens", () -> {
            Scanner s = new Scanner("a b c ");
            s.tokens().count();
            return s.hasNext() + " " + s.hasNextLine() + " [" + (s.hasNextLine() ? s.nextLine() : "") + "]";
        });
        probe("after findAll", () -> {
            Scanner s = new Scanner("a1 b c ");
            s.findAll("\\d").count();
            return s.hasNext() + " " + (s.hasNext() ? s.next() : "");
        });
        probe("after findFirst", () -> {
            Scanner s = new Scanner("a b c");
            s.tokens().findFirst();
            return s.next();
        });
        probe("spliterator tokens", () -> {
            Spliterator<String> sp = new Scanner("a b").tokens().spliterator();
            return sp.characteristics() + " " + sp.estimateSize();
        });
        probe("spliterator findAll", () -> {
            Spliterator<MatchResult> sp = new Scanner("a b").findAll("a").spliterator();
            return sp.characteristics() + " " + sp.estimateSize();
        });
        probe("parallel flags", () -> new Scanner("a b").tokens().isParallel());
        probe("findAll empty matches", () -> text(new Scanner("aab").findAll("a*")));
        probe("findAll empty pattern", () -> text(new Scanner("ab").findAll("")));
        probe("findAll empty pattern on empty", () -> text(new Scanner("").findAll("")));
        probe("findAll x*", () -> text(new Scanner("ab cd").findAll("x*")));
        probe("findAll $", () -> text(new Scanner("ab").findAll("$")));
        probe("findAll ^", () -> text(new Scanner("ab\ncd").findAll("^")));
        probe("findAll (?m)^", () -> new Scanner("ab\ncd").findAll("(?m)^").map(MatchResult::start).toList());
        probe("findAll \\b", () -> new Scanner("ab cd").findAll("\\b").map(MatchResult::start).toList());
        probe("findAll lines", () -> text(new Scanner("ab\ncd\n").findAll(".*")));
        probe("findAll null result groups", () -> {
            MatchResult m = new Scanner("ab").findAll("(x)?(?<n>a)b").findFirst().get();
            return m.groupCount() + " " + m.group(1) + " " + m.group("n") + " " + m.start("n") + " " + m.hasMatch()
                    + " " + m.namedGroups();
        });
        probe("match snapshot", () -> {
            Scanner s = new Scanner("ab cd");
            s.next();
            MatchResult m = s.match();
            s.next();
            s.close();
            return m.group() + m.start() + m.end() + m.hasMatch() + m.namedGroups();
        });
        probe("findInLine named", () -> {
            Scanner s = new Scanner("ab");
            s.findInLine("(?<x>a)");
            return s.match().group("x") + s.match().namedGroups() + s.match().group("y");
        });
        probe("next named", () -> {
            Scanner s = new Scanner("ab");
            s.next();
            return s.match().group("y");
        });
        probe("next group 1", () -> {
            Scanner s = new Scanner("ab");
            s.next();
            return s.match().group(1);
        });
        probe("nextLine group 2", () -> {
            Scanner s = new Scanner("ab");
            s.nextLine();
            return s.match().group(2);
        });

        System.out.println("-- failing reader");
        probe("failing tokens", () -> {
            Scanner s = new Scanner(new Pieces(true, false, "a ", "b"));
            return s.tokens().toList() + " " + s.ioException();
        });
        probe("failing findAll", () -> {
            Scanner s = new Scanner(new Pieces(true, false, "a ", "b"));
            return text(s.findAll("\\w")) + " " + s.ioException();
        });
        probe("failing findInLine", () -> {
            Scanner s = new Scanner(new Pieces(true, false, "ab", "cd"));
            return s.findInLine("cd") + " " + s.ioException() + " " + s.hasNext() + " " + s.next();
        });
        probe("failing skip", () -> {
            Scanner s = new Scanner(new Pieces(true, false, "ab"));
            s.skip("abc");
            return "skipped";
        });
        probe("close failing", () -> {
            Scanner s = new Scanner(new Pieces(false, true, "a"));
            s.close();
            return s.ioException();
        });
        probe("zero reads", () -> {
            Scanner s = new Scanner(new Pieces(false, false, "", "", "ab", "", "c"));
            return s.findWithinHorizon("abc", 0);
        });

        System.out.println("-- reads");
        probe("horizon reads", () -> new Scanner(new Pieces(false, false, "ab", "cd", "ef")).findWithinHorizon("x", 3));
        probe("horizon found reads", () -> new Scanner(new Pieces(false, false, "ab", "cd", "ef")).findWithinHorizon("b", 3));
        probe("horizon end reads", () -> new Scanner(new Pieces(false, false, "ab", "cd", "ef")).findWithinHorizon("cd", 4));
        probe("horizon greedy reads", () -> new Scanner(new Pieces(false, false, "ab", "bb", "ef")).findWithinHorizon("ab+", 4));
        probe("inLine reads", () -> new Scanner(new Pieces(false, false, "ab", "cd\n", "ef")).findInLine("b"));
        probe("inLine miss reads", () -> new Scanner(new Pieces(false, false, "ab", "cd\n", "ef")).findInLine("x"));
        probe("inLine later line", () -> new Scanner(new Pieces(false, false, "a\nx")).findInLine("x"));
        probe("inLine cr", () -> new Scanner(new Pieces(false, false, "a\r", "\nx")).findInLine("x"));
        probe("skip reads", () -> new Scanner(new Pieces(false, false, "ab", "cd", "ef")).skip("ab"));
        probe("skip miss reads", () -> new Scanner(new Pieces(false, false, "ab", "cd", "ef")).skip("x"));
        probe("skip greedy reads", () -> new Scanner(new Pieces(false, false, "aa", "ab")).skip("a+"));
        probe("findAll reads", () -> {
            Scanner s = new Scanner(new Pieces(false, false, "ab", "cd", "ef"));
            return s.findAll("[a-z]").findFirst().map(MatchResult::group);
        });
        probe("tokens reads", () -> {
            Scanner s = new Scanner(new Pieces(false, false, "ab ", "cd ", "ef"));
            return s.tokens().findFirst();
        });

        System.out.println("-- toString");
        probe("fresh", () -> new Scanner("ab cd").toString());
        probe("after next", () -> {
            Scanner s = new Scanner("ab cd");
            s.next();
            return s.toString();
        });
        probe("after failed", () -> {
            Scanner s = new Scanner("ab cd");
            try {
                s.nextInt();
            } catch (Exception e) {
                System.out.println("    " + e.getClass().getName());
            }
            return s.toString();
        });
        probe("reader fresh", () -> new Scanner(new Pieces(false, false, "ab")).toString());
        probe("reader after end", () -> {
            Scanner s = new Scanner(new Pieces(false, false, "ab"));
            s.next();
            return s.toString();
        });
        probe("settings", () -> new Scanner("ab").useDelimiter("a|b").useRadix(16).useLocale(java.util.Locale.ROOT).toString());
        probe("skipped", () -> {
            Scanner s = new Scanner(",ab,cd").useDelimiter(",");
            s.hasNext();
            return s.toString();
        });
        probe("closed", () -> {
            Scanner s = new Scanner("ab");
            s.close();
            return s.toString();
        });
    }
}
