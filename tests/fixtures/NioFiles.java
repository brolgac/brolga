import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

/**
 * java.nio.file paths and file operations, and the exception each errno becomes. Runs in a
 * scratch directory that holds `locked` (mode 000), `lockeddir` (mode 000) and `loop`, a
 * symbolic link to itself.
 */
public class NioFiles {
    interface Action {
        Object run() throws Exception;
    }

    static void check(String label, Action action) {
        String cwd = System.getProperty("user.dir");
        try {
            System.out.println(label + " -> " + String.valueOf(action.run()).replace(cwd, "<cwd>"));
        } catch (Exception e) {
            String message = String.valueOf(e.getMessage()).replace(cwd, "<cwd>");
            System.out.println(label + " !! " + e.getClass().getName() + ": " + message);
        }
    }

    static List<String> names(Iterable<Path> paths) {
        List<String> out = new ArrayList<>();
        for (Path p : paths) {
            out.add(p.toString());
        }
        Collections.sort(out);
        return out;
    }

    public static void main(String[] args) throws Exception {
        Path text = Path.of("text.txt");
        check("writeString", () -> Files.writeString(text, "café\nline two\r\nthree"));
        check("readString", () -> Files.readString(text).replace("\r", "\\r"));
        check("readAllBytes", () -> Files.readAllBytes(text).length);
        check("readAllLines", () -> Files.readAllLines(text));
        check("readString latin1", () -> Files.readString(text, StandardCharsets.ISO_8859_1).length());
        check("size", () -> Files.size(text));
        check("append", () -> {
            Files.writeString(text, "+", StandardOpenOption.APPEND);
            Files.write(text, new byte[] { '!' }, StandardOpenOption.APPEND, StandardOpenOption.WRITE);
            return Files.readString(text).endsWith("three+!");
        });
        check("write lines", () -> {
            Files.write(Path.of("lines.txt"), List.of("x", "yü"));
            return Files.size(Path.of("lines.txt")) + " " + Files.readAllLines(Path.of("lines.txt"), StandardCharsets.UTF_8);
        });
        check("line endings", () -> {
            Files.writeString(Path.of("l.txt"), "a\nb\r\nc\rd\n\ne");
            return Files.readAllLines(Path.of("l.txt"));
        });
        check("streams", () -> {
            try (OutputStream out = Files.newOutputStream(Path.of("s.bin"))) {
                out.write(new byte[] { 1, 2, 3 });
                out.write(4);
            }
            try (InputStream in = Files.newInputStream(Path.of("s.bin"), StandardOpenOption.READ)) {
                return in.read() + " " + in.readAllBytes().length + " " + in.read();
            }
        });
        check("buffered", () -> {
            try (BufferedWriter w = Files.newBufferedWriter(Path.of("b.txt"))) {
                w.write("one");
                w.newLine();
                w.write("two");
            }
            try (BufferedReader r = Files.newBufferedReader(Path.of("b.txt"), StandardCharsets.UTF_8)) {
                return r.readLine() + "|" + r.readLine() + "|" + r.readLine();
            }
        });
        check("closed streams", () -> {
            InputStream in = Files.newInputStream(text);
            in.close();
            in.close();
            try {
                in.read();
            } catch (Exception e) {
                OutputStream out = Files.newOutputStream(Path.of("c.txt"));
                out.close();
                try {
                    out.write(1);
                } catch (Exception e2) {
                    return e.getClass().getName() + " " + e.getMessage() + " " + e2.getClass().getName();
                }
            }
            return "no exception";
        });

        Files.write(Path.of("bad.txt"), new byte[] { 'a', (byte) 0xff, 'b' });
        check("readString missing", () -> Files.readString(Path.of("missing")));
        check("readString dir", () -> Files.readString(Path.of(".")));
        check("readAllBytes dir", () -> Files.readAllBytes(Path.of(".")));
        check("readString locked", () -> Files.readString(Path.of("locked")));
        check("readString notdir", () -> Files.readString(Path.of("text.txt/x")));
        check("readString loop", () -> Files.readString(Path.of("loop")));
        check("writeString loop", () -> Files.writeString(Path.of("loop"), "x"));
        check("writeString dir", () -> Files.writeString(Path.of("."), "x"));
        check("size loop", () -> Files.size(Path.of("loop")));
        check("exists loop", () -> Files.exists(Path.of("loop")) + " " + Files.notExists(Path.of("loop"))
                + " " + Files.exists(Path.of("loop"), LinkOption.NOFOLLOW_LINKS) + " "
                + Files.isDirectory(Path.of("loop")));
        check("readString malformed", () -> Files.readString(Path.of("bad.txt")));
        check("readAllLines malformed", () -> Files.readAllLines(Path.of("bad.txt")));
        check("reader malformed", () -> {
            try (BufferedReader r = Files.newBufferedReader(Path.of("bad.txt"))) {
                return r.readLine();
            }
        });
        check("writeString nodir", () -> Files.writeString(Path.of("nodir/x"), "x"));
        check("writeString dir", () -> Files.writeString(Path.of("."), "x"));
        check("writeString locked", () -> Files.writeString(Path.of("locked"), "x"));
        check("writeString lockeddir", () -> Files.writeString(Path.of("lockeddir/x"), "x"));
        check("writeString CREATE_NEW", () -> Files.writeString(text, "x", StandardOpenOption.CREATE_NEW));
        check("writeString no CREATE", () -> Files.writeString(Path.of("nope.txt"), "x", StandardOpenOption.WRITE));
        check("writeString READ", () -> Files.writeString(text, "x", StandardOpenOption.APPEND, StandardOpenOption.READ));
        check("write APPEND+TRUNCATE", () -> Files.write(text, new byte[1], StandardOpenOption.APPEND,
                StandardOpenOption.TRUNCATE_EXISTING));
        check("writeString surrogate", () -> Files.writeString(Path.of("u.txt"), "a\ud800b"));
        check("writeString ascii", () -> Files.writeString(Path.of("u.txt"), "café", StandardCharsets.US_ASCII));
        check("newInputStream missing", () -> Files.newInputStream(Path.of("missing")));
        check("newOutputStream nodir", () -> Files.newOutputStream(Path.of("nodir/x")));
        check("newBufferedReader missing", () -> Files.newBufferedReader(Path.of("missing")));
        check("size missing", () -> Files.size(Path.of("missing")));

        check("createDirectory", () -> Files.createDirectory(Path.of("d")) + " " + Files.isDirectory(Path.of("d")));
        check("createDirectory exists", () -> Files.createDirectory(Path.of("d")));
        check("createDirectory nodir", () -> Files.createDirectory(Path.of("nodir/x")));
        check("createDirectory file", () -> Files.createDirectory(text));
        check("createDirectories", () -> Files.createDirectories(Path.of("m/n/o")) + " " + Files.isDirectory(Path.of("m/n/o")));
        check("createDirectories exists", () -> Files.createDirectories(Path.of("m/n")));
        check("createDirectories file", () -> Files.createDirectories(text));
        check("createDirectories under file", () -> Files.createDirectories(Path.of("text.txt/z")));
        check("createDirectories locked", () -> Files.createDirectories(Path.of("lockeddir/a/b")));
        check("createDirectories absolute", () -> Files.createDirectories(Path.of("p/q").toAbsolutePath()));

        check("queries", () -> Files.exists(text) + " " + Files.exists(Path.of("missing")) + " "
                + Files.exists(Path.of("text.txt/x")) + " " + Files.notExists(Path.of("missing")) + " "
                + Files.notExists(Path.of("text.txt/x")) + " " + Files.notExists(text) + " "
                + Files.isDirectory(Path.of("m")) + " " + Files.isRegularFile(Path.of("m")) + " "
                + Files.isRegularFile(text) + " " + Files.exists(text, LinkOption.NOFOLLOW_LINKS) + " "
                + Files.isDirectory(Path.of("")));
        check("list", () -> {
            try (Stream<Path> s = Files.list(Path.of("m"))) {
                return s.toList();
            }
        });
        check("list sorted", () -> {
            Files.writeString(Path.of("m/b.txt"), "");
            Files.writeString(Path.of("m/a.txt"), "");
            try (Stream<Path> s = Files.list(Path.of("m"))) {
                return s.sorted().toList();
            }
        });
        check("list count", () -> Files.list(Path.of("m")).count());
        check("list forEach", () -> {
            List<String> seen = new ArrayList<>();
            Files.list(Path.of("m")).forEach(p -> seen.add(p.getFileName().toString()));
            Collections.sort(seen);
            return seen;
        });
        check("list missing", () -> Files.list(Path.of("missing")));
        check("list file", () -> Files.list(text));
        check("directory stream", () -> {
            try (DirectoryStream<Path> s = Files.newDirectoryStream(Path.of("m"))) {
                return names(s);
            }
        });
        check("directory stream twice", () -> {
            try (DirectoryStream<Path> s = Files.newDirectoryStream(Path.of("m"))) {
                s.iterator();
                return s.iterator();
            }
        });
        check("directory stream closed", () -> {
            DirectoryStream<Path> s = Files.newDirectoryStream(Path.of("m"));
            s.close();
            return s.iterator();
        });
        check("directory stream file", () -> Files.newDirectoryStream(text));
        check("directory stream missing", () -> Files.newDirectoryStream(Path.of("missing")));

        check("delete missing", () -> {
            Files.delete(Path.of("missing"));
            return "deleted";
        });
        check("delete nonempty", () -> {
            Files.delete(Path.of("m"));
            return "deleted";
        });
        check("delete notdir", () -> {
            Files.delete(Path.of("text.txt/x"));
            return "deleted";
        });
        check("delete lockeddir child", () -> {
            Files.delete(Path.of("lockeddir/x"));
            return "deleted";
        });
        check("delete", () -> {
            Files.delete(Path.of("m/n/o"));
            Files.delete(Path.of("lines.txt"));
            return Files.exists(Path.of("m/n/o")) + " " + Files.exists(Path.of("lines.txt"));
        });
        check("deleteIfExists", () -> Files.deleteIfExists(Path.of("missing")) + " " + Files.deleteIfExists(Path.of("l.txt"))
                + " " + Files.deleteIfExists(Path.of("d")));

        check("path nul", () -> Path.of("a\0b"));
        check("path join", () -> Path.of("", "a") + "|" + Path.of("a", "", "b") + "|" + Path.of("a//b/") + "|"
                + Path.of("/") + "|" + Path.of("//a") + "|" + Path.of("a", "/b") + "|" + Paths.get("x", "y") + "|" + Paths.get(""));
        check("path parts", () -> {
            Path p = Path.of("/a/b/c");
            return p.getFileName() + "|" + p.getParent() + "|" + p.getRoot() + "|" + p.getNameCount() + "|"
                    + p.getName(0) + "|" + p.subpath(1, 3) + "|" + Path.of("/").getFileName() + "|"
                    + Path.of("/").getParent() + "|" + Path.of("/").getNameCount() + "|" + Path.of("a").getParent()
                    + "|" + Path.of("a").getRoot() + "|" + Path.of("a/b").getParent() + "|" + Path.of("/a").getParent();
        });
        check("path empty", () -> {
            Path e = Path.of("");
            return "[" + e + "]" + e.getNameCount() + "|[" + e.getFileName() + "]|" + e.getParent() + "|"
                    + e.isAbsolute() + "|" + e.toAbsolutePath() + "|" + Path.of("a").resolve(e) + "|" + e.resolve("a")
                    + "|[" + e.normalize() + "]|[" + e.getName(0) + "]";
        });
        check("path normalize", () -> Path.of("a/./b/../c").normalize() + "|" + Path.of("../a/..").normalize() + "|"
                + Path.of("/../a").normalize() + "|" + Path.of("a/..").normalize() + "|" + Path.of("./").normalize() + "|"
                + Path.of("../../x/..").normalize() + "|" + Path.of(".").normalize() + "|" + Path.of("/a/./b/.").normalize());
        check("path resolve", () -> Path.of("a").resolve("b") + "|" + Path.of("a").resolve("/b") + "|" + Path.of("/").resolve("b")
                + "|" + Path.of("a/b").resolveSibling("c") + "|" + Path.of("a").resolveSibling("c") + "|"
                + Path.of("/a").resolveSibling("c") + "|" + Path.of("/").resolveSibling("c") + "|" + Path.of("a").resolve(Path.of("b/c")));
        check("path compare", () -> Path.of("a/b").startsWith("a") + " " + Path.of("a/b").startsWith("a/b/c") + " "
                + Path.of("/a").startsWith("a") + " " + Path.of("ab").startsWith("a") + " " + Path.of("/a/b").startsWith("/")
                + " " + Path.of("a/b").endsWith("b") + " " + Path.of("/a/b").endsWith("/a/b") + " " + Path.of("a/b").endsWith("/b")
                + " " + Path.of("a/b").endsWith("a/b") + " " + Path.of("a/b").equals(Path.of("a//b")) + " "
                + Path.of("a").compareTo(Path.of("b")) + " " + Path.of("ab").compareTo(Path.of("a")) + " "
                + Path.of("é").compareTo(Path.of("z")));
        check("path hash", () -> Path.of("a/b").hashCode() + " " + Path.of("café").hashCode() + " " + Path.of("").hashCode());
        check("path surrogate", () -> Path.of("x\ud800y"));
        check("path unencodable", () -> Path.of("a//\u4e2d/").toString().length());
        check("resolve unencodable", () -> Path.of("ok").resolve("\u00ff").toString().length());
        check("path iterate", () -> {
            List<String> parts = new ArrayList<>();
            for (Path n : Path.of("/a/b/c")) {
                parts.add(n.toString());
            }
            for (Path n : Path.of("x/y")) {
                parts.add(n.toString());
            }
            return parts;
        });
        check("path absolute", () -> Path.of("/x").toAbsolutePath() + " " + Path.of("x").toAbsolutePath() + " "
                + Path.of("x").toAbsolutePath().isAbsolute());
        check("path toFile", () -> Path.of("a/b").toFile().getPath() + " " + text.toFile().exists());
        check("path getName range", () -> Path.of("a").getName(3));
        check("path subpath range", () -> Path.of("a/b").subpath(1, 1));
    }
}
