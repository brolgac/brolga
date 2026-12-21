import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.CopyOption;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** File creation, temporary files, times, walks, lines and copies to a stream. */
public class FilesMore {
    interface Action {
        Object run() throws Exception;
    }

    /** Prints what {@code action} returns or throws, with random names replaced. */
    static void check(String label, Action action) {
        String result;
        try {
            result = "-> " + action.run();
        } catch (NullPointerException e) {
            result = "!! NullPointerException";
        } catch (UncheckedIOException e) {
            result = "!! unchecked " + e.getMessage() + " / " + e.getCause().getClass().getName() + ": "
                    + e.getCause().getMessage();
        } catch (Exception e) {
            result = "!! " + e.getClass().getName() + ": " + e.getMessage();
        }
        System.out.println(label + " " + result.replaceAll("[0-9]{12,}", "N"));
    }

    public static void main(String[] args) throws Exception {
        creating();
        temporaries();
        times();
        walks();
        lines();
        streams();
    }

    static void creating() throws IOException {
        Path made = Path.of("made");
        check("createFile", () -> Files.createFile(made) + " " + Files.size(made));
        check("createFile again", () -> Files.createFile(made));
        check("createFile on directory", () -> Files.createFile(Path.of("d")));
        check("createFile on dangling link", () -> Files.createFile(Path.of("dangling")));
        check("its target", () -> Files.exists(Path.of("nowhere")));
        check("createFile without parent", () -> Files.createFile(Path.of("no/made")));
        check("createFile under a file", () -> Files.createFile(Path.of("made/x")));
        check("createFile empty path", () -> Files.createFile(Path.of("")));
        check("createFile null", () -> Files.createFile(null));
    }

    static void temporaries() throws IOException {
        Path d = Path.of("d");
        check("temp file", () -> {
            Path p = Files.createTempFile(d, "pre", ".suf");
            return p + " " + Files.size(p) + " " + p.getParent();
        });
        check("temp file, null names", () -> Files.createTempFile(d, null, null));
        check("temp file, empty names", () -> Files.createTempFile(d, "", ""));
        check("temp directory", () -> Files.createTempDirectory(d, "dir"));
        check("temp directory, null prefix", () -> Files.createTempDirectory(d, null));
        // The default folder is fixed when the JVM starts. A name too long for it shows which one
        // it is without creating anything there.
        check("temp file by default", () -> Files.createTempFile("x".repeat(300), null));
        check("temp directory by default", () -> Files.createTempDirectory("x".repeat(300)));
        check("temp file in the empty path", () -> Files.createTempFile(Path.of(""), "rel", null));
        check("two temp files differ", () -> !Files.createTempFile(d, "two", null).equals(Files.createTempFile(d, "two", null)));
        check("prefix with a slash", () -> Files.createTempFile(d, "a/b", null));
        check("suffix with a slash", () -> Files.createTempFile(d, "a", "/b"));
        check("suffix ending in a slash", () -> Files.createTempFile(d, "a", "y/"));
        check("directory prefix with a slash", () -> Files.createTempDirectory(d, "a/b"));
        check("prefix climbing out", () -> Files.createTempFile(d, "../", null));
        check("prefix of two dots", () -> Files.createTempDirectory(d, ".."));
        check("prefix with NUL", () -> {
            try {
                return Files.createTempFile(d, "a\0b", null);
            } catch (IllegalArgumentException e) {
                return e.getClass().getName();
            }
        });
        check("temp in a missing directory", () -> Files.createTempFile(Path.of("absent"), "x", null));
        check("temp directory in a missing one", () -> Files.createTempDirectory(Path.of("absent"), "x"));
        check("temp in a file", () -> Files.createTempFile(Path.of("made"), "x", null));
        check("temp in a read-only directory", () -> Files.createTempFile(Path.of("readonly"), "x", null));
        check("temp name too long", () -> Files.createTempFile(d, "x".repeat(300), null).toString().length());
        check("temp file, null directory", () -> Files.createTempFile((Path) null, "x", null));
        check("temp directory, null directory", () -> Files.createTempDirectory((Path) null, "x"));
    }

    static String describe(FileTime t) {
        return t + " millis=" + t.toMillis() + " instant=" + t.toInstant() + " hash=" + t.hashCode();
    }

    static void times() {
        for (String name : new String[] {"nanos", "whole", "tenth", "micro", "epoch", "before", "millisecond", "old", "later"}) {
            check("modified " + name, () -> describe(Files.getLastModifiedTime(Path.of("times", name))));
        }
        check("modified through a link", () -> Files.getLastModifiedTime(Path.of("times/link")));
        check("modified of the link", () -> Files.getLastModifiedTime(Path.of("times/link"), LinkOption.NOFOLLOW_LINKS).toMillis() > 1_500_000_000_000L);
        check("modified missing", () -> Files.getLastModifiedTime(Path.of("absent")));
        check("modified dangling", () -> Files.getLastModifiedTime(Path.of("dangling")));
        check("modified under a file", () -> Files.getLastModifiedTime(Path.of("made/x")));
        check("modified null option", () -> Files.getLastModifiedTime(Path.of("made"), (LinkOption) null));
        for (long seconds : new long[] {-62167219201L, -62167219200L, -62135596801L, -62135596800L,
                253402300799L, 253402300800L, 31556889864403199L, -31557014167219200L}) {
            check("seconds " + seconds, () -> FileTime.from(Instant.ofEpochSecond(seconds)) + " millis="
                    + FileTime.from(Instant.ofEpochSecond(seconds)).toMillis());
        }
        for (long millis : new long[] {0, 1, -1, 1500, -1500, Long.MAX_VALUE / 1000}) {
            check("millis " + millis, () -> describe(FileTime.fromMillis(millis)));
        }
        FileTime a = FileTime.fromMillis(1500);
        FileTime b = FileTime.from(Instant.ofEpochMilli(1500));
        FileTime c = FileTime.from(Instant.ofEpochSecond(1, 500_000_001));
        check("compare", () -> a.compareTo(b) + " " + a.compareTo(c) + " " + c.compareTo(a) + " " + a.equals(b) + " "
                + a.equals(c) + " " + a.equals(null) + " " + a.equals("x") + " " + (a.hashCode() == b.hashCode()));
        check("from null instant", () -> FileTime.from((Instant) null));
        check("compare null", () -> a.compareTo(null));
    }

    static List<String> sorted(Stream<Path> paths) {
        try (paths) {
            List<String> names = paths.map(p -> "[" + p + "]").collect(Collectors.toList());
            Collections.sort(names);
            return names;
        }
    }

    /** Whether each directory comes just before everything under it. */
    static boolean isDepthFirst(List<Path> walk) {
        ArrayList<Path> open = new ArrayList<>();
        for (Path p : walk) {
            while (!open.isEmpty() && !open.get(open.size() - 1).equals(p.getParent())) {
                open.remove(open.size() - 1);
            }
            if (open.isEmpty() && !p.equals(walk.get(0))) {
                return false;
            }
            open.add(p);
        }
        return true;
    }

    static void walks() throws IOException {
        Path w = Path.of("w");
        check("walk", () -> sorted(Files.walk(w)));
        check("walk is depth first", () -> {
            try (Stream<Path> s = Files.walk(w)) {
                List<Path> all = s.toList();
                return all.get(0).equals(w) && isDepthFirst(all);
            }
        });
        for (int depth = 0; depth < 4; depth++) {
            int d = depth;
            check("walk to depth " + d, () -> sorted(Files.walk(w, d)));
        }
        check("walk negative depth", () -> Files.walk(w, -1));
        check("walk negative depth, missing", () -> Files.walk(Path.of("absent"), -1));
        check("walk missing", () -> Files.walk(Path.of("absent")));
        check("walk null", () -> Files.walk(null));
        check("walk null option", () -> Files.walk(w, (FileVisitOption) null));
        check("walk a file", () -> sorted(Files.walk(Path.of("w/a/f"))));
        check("walk under a file", () -> Files.walk(Path.of("w/a/f/x")));
        check("walk a dangling link", () -> sorted(Files.walk(Path.of("w/c/dangling"))));
        check("follow a dangling link", () -> sorted(Files.walk(Path.of("w/c/dangling"), FileVisitOption.FOLLOW_LINKS)));
        check("walk a link", () -> sorted(Files.walk(Path.of("w/c/toa"))));
        check("follow a link", () -> sorted(Files.walk(Path.of("w/c/toa"), 1, FileVisitOption.FOLLOW_LINKS)));
        check("walk trailing slash", () -> sorted(Files.walk(Path.of("w/a/"), 1)));
        check("walk the empty path", () -> sorted(Files.walk(Path.of(""), 0)));
        check("walk the empty path deeper", () -> sorted(Files.walk(Path.of(""), 1)).contains("[w]"));
        check("follow into a cycle", () -> sorted(Files.walk(Path.of("w/c"), FileVisitOption.FOLLOW_LINKS)));
        check("follow into a cycle above", () -> sorted(Files.walk(Path.of("w/a/b"), FileVisitOption.FOLLOW_LINKS)));
        check("cycle beyond the depth", () -> sorted(Files.walk(Path.of("w/a"), 2, FileVisitOption.FOLLOW_LINKS)));
        check("cycle within the depth", () -> sorted(Files.walk(Path.of("w/a"), 3, FileVisitOption.FOLLOW_LINKS)));
        check("follow a link to its own directory", () -> sorted(Files.walk(Path.of("self"), FileVisitOption.FOLLOW_LINKS)));
        check("follow option twice", () -> sorted(Files.walk(Path.of("self"), 1, FileVisitOption.FOLLOW_LINKS, FileVisitOption.FOLLOW_LINKS)));
        check("walk a link to itself", () -> sorted(Files.walk(Path.of("circle"))));
        check("follow a link to itself", () -> sorted(Files.walk(Path.of("circle"), FileVisitOption.FOLLOW_LINKS)));
        check("follow past a link to itself", () -> sorted(Files.walk(Path.of("holder"), FileVisitOption.FOLLOW_LINKS)));
        check("follow a link that points under a file", () -> sorted(Files.walk(Path.of("beneath"), FileVisitOption.FOLLOW_LINKS)));
        check("modified through such a link", () -> Files.getLastModifiedTime(Path.of("beneath/under")));
        check("walk into an unreadable directory", () -> sorted(Files.walk(Path.of("denied"))));
        check("stop above it", () -> sorted(Files.walk(Path.of("denied"), 1)));
        check("walk an unreadable directory", () -> Files.walk(Path.of("denied/locked")));
        check("unreadable directory at depth 0", () -> sorted(Files.walk(Path.of("denied/locked"), 0)));
        check("walk an unsearchable directory", () -> sorted(Files.walk(Path.of("unsearchable"))));
        check("closed walk", () -> {
            Stream<Path> s = Files.walk(w);
            s.close();
            return s.count();
        });
        check("walk closed midway", () -> {
            Stream<Path> s = Files.walk(w);
            var it = s.iterator();
            it.next();
            s.close();
            return it.next();
        });
        check("walk used twice", () -> {
            Stream<Path> s = Files.walk(w);
            s.count();
            return s.count();
        });
        // A directory is read when the walk reaches it.
        check("walk sees what is made ahead of it", () -> {
            Files.createDirectories(Path.of("lazy/sub"));
            ArrayList<String> names = new ArrayList<>();
            try (Stream<Path> s = Files.walk(Path.of("lazy"))) {
                s.forEach(p -> {
                    names.add(p.toString());
                    if (names.size() == 1) {
                        try {
                            Files.writeString(Path.of("lazy/sub/later"), "");
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    }
                });
            }
            return names;
        });
        check("walk skips what has gone", () -> {
            Files.createDirectories(Path.of("going/sub"));
            ArrayList<String> names = new ArrayList<>();
            try (Stream<Path> s = Files.walk(Path.of("going"))) {
                s.forEach(p -> {
                    names.add(p.toString());
                    if (names.size() == 1) {
                        new File("going/sub").delete();
                    }
                });
            }
            return names;
        });
        check("delete a tree", () -> {
            Files.createDirectories(Path.of("doomed/a/b"));
            Files.writeString(Path.of("doomed/a/b/f"), "x");
            try (Stream<Path> s = Files.walk(Path.of("doomed"))) {
                s.sorted(Comparator.reverseOrder()).forEach(p -> new File(p.toString()).delete());
            }
            return Files.exists(Path.of("doomed"));
        });
    }

    static String show(Stream<String> lines) {
        try (lines) {
            return lines.map(l -> "<" + l.replace("\r", "\\r") + ">").collect(Collectors.joining());
        }
    }

    /** The lines delivered, and the failure that stopped them. */
    static String consume(Stream<String> lines) {
        int[] count = {0};
        try (lines) {
            lines.forEach(l -> count[0]++);
            return count[0] + " lines";
        } catch (UncheckedIOException e) {
            return count[0] + " lines, then " + e.getMessage();
        }
    }

    static Path put(String name, byte[] bytes) throws IOException {
        return Files.write(Path.of(name), bytes);
    }

    static Stream<String> linesUnchecked(Path p) {
        try {
            return Files.lines(p);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void lines() throws IOException {
        String[] texts = {"", "a", "a\n", "a\nb", "a\n\nb\n\n", "\n", "a\r\nb\r\n", "a\rb\r", "a\r\r\nb", "\r", "\r\n",
                "a b\u0085c\fd", "﻿bom\nx", "é\n中\n😀"};
        for (int i = 0; i < texts.length; i++) {
            Path p = put("text", texts[i].getBytes(StandardCharsets.UTF_8));
            check("lines " + i, () -> show(Files.lines(p)));
            check("latin1 lines " + i, () -> show(Files.lines(p, StandardCharsets.ISO_8859_1)));
        }
        Path bad = put("bad", new byte[] {'a', '\n', 'b', '\n', (byte) 0xff, '\n', 'c', '\n'});
        check("bad utf-8", () -> consume(Files.lines(bad)));
        check("bad ascii", () -> consume(Files.lines(bad, StandardCharsets.US_ASCII)));
        check("bad utf-8, first line", () -> Files.lines(bad).findFirst());
        ByteArrayOutputStream big = new ByteArrayOutputStream();
        for (int i = 0; i < 3000; i++) {
            big.write(("line " + i + "\n").getBytes(StandardCharsets.UTF_8));
        }
        big.write(0xff);
        Path late = put("late", big.toByteArray());
        check("bad byte late", () -> consume(Files.lines(late)));
        check("truncated", () -> consume(Files.lines(put("truncated", new byte[] {'a', '\n', (byte) 0xe4, (byte) 0xb8}))));
        check("surrogate", () -> consume(Files.lines(put("surrogate", new byte[] {(byte) 0xed, (byte) 0xa0, (byte) 0x80}))));
        check("utf-16", () -> show(Files.lines(put("wide", "x\ny\n".getBytes(StandardCharsets.UTF_16)), StandardCharsets.UTF_16)));
        check("lines of a missing file", () -> Files.lines(Path.of("absent")));
        check("lines of a directory", () -> consume(Files.lines(Path.of("d"))));
        check("lines of an unreadable file", () -> Files.lines(Path.of("unreadable")));
        check("lines null path", () -> Files.lines(null));
        check("lines null charset", () -> Files.lines(Path.of("text"), null));
        check("lines null charset, missing", () -> Files.lines(Path.of("absent"), null));
        check("lines of /dev/null", () -> consume(Files.lines(Path.of("/dev/null"))));
        Path p = put("three", "one\ntwo\nthree\n".getBytes(StandardCharsets.UTF_8));
        check("closed before use", () -> {
            Stream<String> s = Files.lines(p);
            s.close();
            return s.count();
        });
        check("closed twice", () -> {
            Stream<String> s = Files.lines(p);
            s.close();
            s.close();
            return "ok";
        });
        check("used twice", () -> {
            Stream<String> s = Files.lines(p);
            s.count();
            return s.count();
        });
        check("own close handler", () -> {
            try (Stream<String> s = Files.lines(p).onClose(() -> System.out.println("  closing"))) {
                return s.filter(l -> l.contains("t")).map(String::toUpperCase).sorted().toList();
            }
        });
        check("skip and limit", () -> Files.lines(p).skip(1).limit(1).toList());
        check("deleted after opening", () -> {
            Path doomed = put("short-lived", "1\n2\n".getBytes(StandardCharsets.UTF_8));
            try (Stream<String> s = Files.lines(doomed)) {
                Files.delete(doomed);
                return s.toList();
            }
        });
        check("inside flatMap", () -> Stream.of(p, p).flatMap(FilesMore::linesUnchecked).count());
    }

    static void streams() throws IOException {
        Path body = put("body", "BODY".getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        check("to a stream", () -> Files.copy(body, out) + " " + out);
        check("missing to a stream", () -> Files.copy(Path.of("absent"), out));
        check("directory to a stream", () -> Files.copy(Path.of("d"), out));
        check("to a null stream", () -> Files.copy(body, (OutputStream) null));
        check("missing to a null stream", () -> Files.copy(Path.of("absent"), (OutputStream) null));
        Path in = Path.of("from-stream");
        InputStream watched = new ByteArrayInputStream(new byte[] {'I', 'N'}) {
            @Override
            public void close() {
                System.out.println("  closed");
            }
        };
        check("from a stream", () -> Files.copy(watched, in) + " " + Files.readString(in));
        for (CopyOption option : new CopyOption[] {StandardCopyOption.COPY_ATTRIBUTES, StandardCopyOption.ATOMIC_MOVE,
                LinkOption.NOFOLLOW_LINKS}) {
            check("from a stream with " + option, () -> Files.copy(watched, in, option));
        }
        check("from a stream, null option", () -> {
            try {
                return Files.copy(watched, in, (CopyOption) null);
            } catch (NullPointerException e) {
                return e.getMessage();
            }
        });
        check("from a null stream", () -> Files.copy((InputStream) null, in, StandardCopyOption.REPLACE_EXISTING));
        check("copy null source", () -> Files.copy((Path) null, in));
        check("copy null target", () -> Files.copy(body, (Path) null));
        check("move null source", () -> Files.move(null, in));
        check("move null target", () -> Files.move(body, null));
        check("same file spelled otherwise", () -> Files.copy(body, Path.of("d/../body"), StandardCopyOption.REPLACE_EXISTING));
        check("move onto the same file", () -> Files.move(body, Path.of("d/../body")));
        check("still there", () -> Files.readString(body));
    }
}
