import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.FileVisitor;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** {@code Files.walkFileTree} and {@code Files.find}: what each callback sees and what each result does. */
public class FilesWalkTree {
    enum Kind { PRE, FILE, FAILED, POST }

    /** Logs every callback, and answers with {@code result} when {@code kind} reaches {@code on}. */
    static class Logging implements FileVisitor<Path> {
        final StringBuilder log = new StringBuilder();
        Kind kind;
        String on;
        FileVisitResult result;
        /** Run at the start of each callback, before it answers. */
        Effect effect;

        interface Effect {
            void at(Kind kind, Path path) throws IOException;
        }

        Logging() {
        }

        Logging(Kind kind, String on, FileVisitResult result) {
            this.kind = kind;
            this.on = on;
            this.result = result;
        }

        static String describe(BasicFileAttributes a) {
            return (a.isDirectory() ? "D" : "") + (a.isRegularFile() ? "F" : "") + (a.isSymbolicLink() ? "L" : "")
                    + (a.isOther() ? "O" : "") + (a.isRegularFile() ? " " + a.size() : "")
                    + (a.fileKey() == null ? " nokey" : "");
        }

        FileVisitResult answer(Kind k, Path p) throws IOException {
            if (effect != null) {
                effect.at(k, p);
            }
            return k == kind && p.getFileName() != null && p.getFileName().toString().equals(on) ? result
                    : FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
            log.append("  pre ").append(dir).append(' ').append(describe(attrs)).append('\n');
            return answer(Kind.PRE, dir);
        }

        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
            log.append("  file ").append(file).append(' ').append(describe(attrs)).append('\n');
            return answer(Kind.FILE, file);
        }

        @Override
        public FileVisitResult visitFileFailed(Path file, IOException exc) throws IOException {
            log.append("  failed ").append(file).append(' ').append(exc.getClass().getName()).append(": ")
                    .append(exc.getMessage()).append('\n');
            return answer(Kind.FAILED, file);
        }

        @Override
        public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
            log.append("  post ").append(dir).append(' ')
                    .append(exc == null ? "ok" : exc.getClass().getName() + ": " + exc.getMessage()).append('\n');
            return answer(Kind.POST, dir);
        }
    }

    static final Set<FileVisitOption> FOLLOW = EnumSet.of(FileVisitOption.FOLLOW_LINKS);
    static final Set<FileVisitOption> PLAIN = EnumSet.noneOf(FileVisitOption.class);

    static void walk(String label, Path start, Set<FileVisitOption> options, int depth, Logging v) {
        String end;
        try {
            Path returned = Files.walkFileTree(start, options, depth, v);
            end = "returned " + returned + (returned == start ? " (the start)" : " (another path)");
        } catch (NullPointerException e) {
            end = "!! NullPointerException";
        } catch (Throwable e) {
            end = "!! " + e.getClass().getName() + ": " + e.getMessage();
        }
        System.out.println(label);
        System.out.print(v.log);
        System.out.println("  " + end);
    }

    static void walk(String label, Path start, Logging v) {
        walk(label, start, PLAIN, Integer.MAX_VALUE, v);
    }

    public static void main(String[] args) throws Exception {
        starts();
        depths();
        followingLinks();
        failures();
        results();
        changesDuringTheWalk();
        simpleVisitor();
        arguments();
        finding();
        deleting();
        unreadableTargets();
        deletingFollowingLinks();
    }

    static void starts() {
        Path w = Path.of("w");
        walk("whole tree", w, new Logging());
        walk("directory", w.resolve("a"), new Logging());
        walk("file", w.resolve("a/f"), new Logging());
        walk("link to a file", w.resolve("a/lf"), new Logging());
        walk("link to a directory", w.resolve("c/toa"), new Logging());
        walk("dangling link", w.resolve("c/dangling"), new Logging());
        walk("link to itself", Path.of("circle"), new Logging());
        walk("missing", w.resolve("nope"), new Logging());
        walk("under a file", w.resolve("a/f/x"), new Logging());
        walk("under a link to itself", Path.of("circle/x"), new Logging());
        walk("empty path", Path.of(""), new Logging(), 0);
        walk("dot", Path.of("w/a/."), new Logging());
        walk("dot dot", Path.of("w/a/b/.."), new Logging());
    }

    static void walk(String label, Path start, Logging v, int depth) {
        walk(label, start, PLAIN, depth, v);
    }

    static void depths() {
        Path w = Path.of("w");
        for (int depth : new int[] { 0, 1, 2, 3 }) {
            walk("directory, depth " + depth, w, PLAIN, depth, new Logging());
        }
        walk("file, depth 0", w.resolve("a/f"), PLAIN, 0, new Logging());
        walk("link, depth 0, following", w.resolve("a/lf"), FOLLOW, 0, new Logging());
        walk("link to a directory, depth 0, following", w.resolve("c/toa"), FOLLOW, 0, new Logging());
        walk("link to a directory, depth 1, following", w.resolve("c/toa"), FOLLOW, 1, new Logging());
        walk("missing, depth 0", w.resolve("nope"), PLAIN, 0, new Logging());
        walk("unreadable, depth 0", w.resolve("denied/locked"), PLAIN, 0, new Logging());
        walk("unreadable, depth 1", w.resolve("denied/locked"), PLAIN, 1, new Logging());
        walk("unreadable, depth 2", w.resolve("denied"), PLAIN, 2, new Logging());
    }

    static void followingLinks() {
        Path w = Path.of("w");
        walk("whole tree, following", w, FOLLOW, Integer.MAX_VALUE, new Logging());
        walk("links, following", w.resolve("c"), FOLLOW, Integer.MAX_VALUE, new Logging());
        walk("link to a directory, following", w.resolve("c/toa"), FOLLOW, Integer.MAX_VALUE, new Logging());
        walk("dangling link, following", w.resolve("c/dangling"), FOLLOW, Integer.MAX_VALUE, new Logging());
        walk("link to itself, following", Path.of("circle"), FOLLOW, Integer.MAX_VALUE, new Logging());
        walk("a directory that links to itself, following", w.resolve("self"), FOLLOW, Integer.MAX_VALUE,
                new Logging());
        walk("a directory that links to itself", w.resolve("self"), new Logging());
        walk("a loop through two links, following", Path.of("loop"), FOLLOW, Integer.MAX_VALUE, new Logging());
        walk("a link to a parent, following, depth 3", w.resolve("a"), FOLLOW, 3, new Logging());
    }

    static void failures() {
        Path w = Path.of("w");
        walk("an unreadable directory", w.resolve("denied"), new Logging());
        walk("an unsearchable directory", w.resolve("unsearchable"), new Logging());
        walk("the same, following", w.resolve("denied"), FOLLOW, Integer.MAX_VALUE, new Logging());
        walk("a link to an unreadable directory", w.resolve("denied/tolocked"), FOLLOW, Integer.MAX_VALUE,
                new Logging());
        walk("a path through an unsearchable directory", w.resolve("unsearchable/f"), new Logging());
        walk("a path through an unreadable directory", w.resolve("denied/locked/f"), new Logging());
        walk("a file that cannot be read", w.resolve("noread"), new Logging());
        walk("special files", Path.of("special"), new Logging());
        walk("a fifo, following", Path.of("special/pipe"), FOLLOW, 0, new Logging());
        walk("a device", Path.of("/dev/null"), new Logging());
    }

    /** The entries of {@code dir}, in the order the walk reaches them. */
    static List<String> entries(Path dir) throws IOException {
        try (Stream<Path> list = Files.list(dir)) {
            return list.map(p -> p.getFileName().toString()).collect(Collectors.toList());
        }
    }

    static void results() throws IOException {
        Path flat = Path.of("flat");
        // Every result at every callback, for every entry of two folders in the order they are listed.
        for (FileVisitResult result : FileVisitResult.values()) {
            for (Kind kind : Kind.values()) {
                for (String name : kind == Kind.FAILED ? List.of("locked") : entries(flat)) {
                    Path start = kind == Kind.FAILED ? Path.of("w/denied") : flat;
                    walk(result + " from " + kind + " of " + name, start, PLAIN, Integer.MAX_VALUE,
                            new Logging(kind, name, result));
                }
            }
        }
        walk("the start returns SKIP_SIBLINGS before", flat, PLAIN, Integer.MAX_VALUE,
                new Logging(Kind.PRE, "flat", FileVisitResult.SKIP_SIBLINGS));
        walk("the start returns SKIP_SUBTREE before", flat, PLAIN, Integer.MAX_VALUE,
                new Logging(Kind.PRE, "flat", FileVisitResult.SKIP_SUBTREE));
        walk("the start returns TERMINATE before", flat, PLAIN, Integer.MAX_VALUE,
                new Logging(Kind.PRE, "flat", FileVisitResult.TERMINATE));
        walk("the start returns SKIP_SIBLINGS after", flat, PLAIN, Integer.MAX_VALUE,
                new Logging(Kind.POST, "flat", FileVisitResult.SKIP_SIBLINGS));
        walk("the start returns TERMINATE after", flat, PLAIN, Integer.MAX_VALUE,
                new Logging(Kind.POST, "flat", FileVisitResult.TERMINATE));
        walk("a file start returns TERMINATE", Path.of("flat/f1"), PLAIN, Integer.MAX_VALUE,
                new Logging(Kind.FILE, "f1", FileVisitResult.TERMINATE));
        walk("a missing start returns SKIP_SUBTREE", Path.of("nope"), PLAIN, Integer.MAX_VALUE,
                new Logging(Kind.FAILED, "nope", FileVisitResult.SKIP_SUBTREE));
        for (Kind kind : Kind.values()) {
            for (String name : List.of("flat", entries(flat).get(0))) {
                walk("null from " + kind + " of " + name, flat, PLAIN, Integer.MAX_VALUE,
                        new Logging(kind, name, null));
            }
        }
        // A failure to list is reported at the directory and the walk goes on.
        walk("failure then SKIP_SUBTREE", Path.of("w/denied"), PLAIN, Integer.MAX_VALUE,
                new Logging(Kind.FAILED, "locked", FileVisitResult.SKIP_SUBTREE));
    }

    /** Throws {@code toThrow} at the callback of {@code kind} for {@code on}. */
    static Logging throwing(Kind kind, String on, Throwable toThrow) {
        Logging v = new Logging();
        v.effect = (k, p) -> {
            if (k == kind && p.getFileName().toString().equals(on)) {
                if (toThrow instanceof IOException e) {
                    throw e;
                }
                if (toThrow instanceof RuntimeException e) {
                    throw e;
                }
                throw (Error) toThrow;
            }
        };
        return v;
    }

    static void changesDuringTheWalk() throws IOException {
        Path v = Path.of("v");
        walk("the visitor throws an IOException from a file", v, PLAIN, Integer.MAX_VALUE,
                throwing(Kind.FILE, "f1", new IOException("boom")));
        walk("the visitor throws from a directory", v, PLAIN, Integer.MAX_VALUE,
                throwing(Kind.PRE, "d1", new IOException("boom")));
        walk("the visitor throws after a directory", v, PLAIN, Integer.MAX_VALUE,
                throwing(Kind.POST, "d1", new java.io.FileNotFoundException("gone")));
        walk("the visitor throws from a failure", Path.of("w/denied"), PLAIN, Integer.MAX_VALUE,
                throwing(Kind.FAILED, "locked", new IOException("boom")));
        walk("the visitor throws a runtime exception", v, PLAIN, Integer.MAX_VALUE,
                throwing(Kind.FILE, "f1", new IllegalStateException("rt")));
        walk("the visitor throws an error", v, PLAIN, Integer.MAX_VALUE,
                throwing(Kind.FILE, "f1", new AssertionError("err")));
        // The first file to be reached removes the one that would be reached next.
        Logging remover = new Logging();
        remover.effect = (k, p) -> {
            if (k == Kind.FILE && p.getFileName().toString().equals("f1")) {
                for (String name : entries(p.getParent())) {
                    if (!name.equals("f1")) {
                        deleteTree(p.getParent().resolve(name));
                    }
                }
            }
        };
        walk("the visitor removes what comes next", Path.of("v"), PLAIN, Integer.MAX_VALUE, remover);
        System.out.println("  left: " + entries(Path.of("v")).stream().sorted().collect(Collectors.toList()));
        // Every other entry is removed when the first one is reached.
        Logging early = new Logging();
        early.effect = (k, p) -> {
            if (k == Kind.PRE && p.getParent() != null && p.getParent().equals(Path.of("v2"))
                    && Files.exists(Path.of("v2/d1"))) {
                for (String name : entries(Path.of("v2"))) {
                    if (!name.equals(p.getFileName().toString())) {
                        deleteTree(Path.of("v2").resolve(name));
                    }
                }
            }
        };
        walk("the visitor removes sibling directories", Path.of("v2"), PLAIN, Integer.MAX_VALUE, early);
        // A directory that is replaced by a file after it was listed.
        Logging swap = new Logging();
        swap.effect = (k, p) -> {
            if (k == Kind.FILE && p.getFileName().toString().equals("g1")) {
                Path d = Path.of("v3/sw");
                deleteTree(d);
                Files.writeString(d, "now a file");
            }
        };
        walk("the visitor replaces a directory by a file", Path.of("v3"), PLAIN, Integer.MAX_VALUE, swap);
        // The walk adds a file next to the one being visited.
        Logging adder = new Logging();
        adder.effect = (k, p) -> {
            if (k == Kind.FILE && p.getFileName().toString().equals("h1")) {
                Files.writeString(p.resolveSibling("added"), "x");
            }
        };
        walk("the visitor adds a file", Path.of("v4"), PLAIN, Integer.MAX_VALUE, adder);
        System.out.println("  added exists: " + Files.exists(Path.of("v4/added")));
    }

    static void deleteTree(Path path) throws IOException {
        if (Files.isDirectory(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            for (String name : entries(path)) {
                deleteTree(path.resolve(name));
            }
        }
        Files.deleteIfExists(path);
    }

    static void simpleVisitor() throws IOException {
        SimpleFileVisitor<Path> visitor = new SimpleFileVisitor<>() {
        };
        Path w = Path.of("w");
        BasicFileAttributes attrs = Files.readAttributes(w, BasicFileAttributes.class);
        System.out.println("pre " + visitor.preVisitDirectory(w, attrs));
        System.out.println("file " + visitor.visitFile(w, attrs));
        System.out.println("post " + visitor.postVisitDirectory(w, null));
        Runnable[] misuse = {
            () -> call(() -> visitor.preVisitDirectory(null, attrs)),
            () -> call(() -> visitor.preVisitDirectory(w, null)),
            () -> call(() -> visitor.visitFile(null, attrs)),
            () -> call(() -> visitor.visitFile(w, null)),
            () -> call(() -> visitor.visitFileFailed(w, new IOException("failed"))),
            () -> call(() -> visitor.visitFileFailed(null, new IOException("failed"))),
            () -> call(() -> visitor.visitFileFailed(w, null)),
            () -> call(() -> visitor.postVisitDirectory(w, new IOException("post"))),
            () -> call(() -> visitor.postVisitDirectory(null, null)),
        };
        for (Runnable r : misuse) {
            r.run();
        }
        // The default visitor stops a walk at the first failure.
        try {
            Files.walkFileTree(w, visitor);
            System.out.println("walked everything");
        } catch (IOException e) {
            System.out.println("default visitor: " + e.getClass().getName() + ": " + e.getMessage());
        }
        try {
            Files.walkFileTree(w.resolve("a"), visitor);
            System.out.println("walked a");
        } catch (IOException e) {
            System.out.println("default visitor: " + e.getClass().getName() + ": " + e.getMessage());
        }
        System.out.println(java.util.Arrays.toString(FileVisitResult.values()));
        System.out.println(FileVisitResult.valueOf("SKIP_SIBLINGS").ordinal());
    }

    interface Call {
        Object run() throws Exception;
    }

    static void call(Call call) {
        try {
            System.out.println("-> " + call.run());
        } catch (NullPointerException e) {
            System.out.println("!! NullPointerException");
        } catch (Exception e) {
            System.out.println("!! " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    static void arguments() {
        Path w = Path.of("w");
        FileVisitor<Path> v = new SimpleFileVisitor<>() {
        };
        call(() -> Files.walkFileTree(null, v));
        call(() -> Files.walkFileTree(w, null));
        call(() -> Files.walkFileTree(w, null, 1, v));
        call(() -> Files.walkFileTree(w, PLAIN, 1, null));
        call(() -> Files.walkFileTree(w, PLAIN, -1, v));
        call(() -> Files.walkFileTree(w, PLAIN, Integer.MIN_VALUE, v));
        Set<FileVisitOption> withNull = new HashSet<>();
        withNull.add(null);
        call(() -> Files.walkFileTree(w, withNull, 1, v));
        call(() -> Files.walkFileTree(w.resolve("a/f"), PLAIN, 0, v));
        call(() -> Files.walkFileTree(w.resolve("a/f"), FOLLOW, 0, null));
        call(() -> Files.walkFileTree(null, null));
        call(() -> Files.walkFileTree(w.resolve("nope"), PLAIN, -1, v));
        Set<FileVisitOption> several = EnumSet.allOf(FileVisitOption.class);
        call(() -> Files.walkFileTree(w.resolve("a/f"), several, 0, v));
    }

    static void finding() throws IOException {
        Path w = Path.of("w");
        BiPredicate<Path, BasicFileAttributes> all = (p, a) -> true;
        BiPredicate<Path, BasicFileAttributes> files = (p, a) -> a.isRegularFile();
        BiPredicate<Path, BasicFileAttributes> links = (p, a) -> a.isSymbolicLink();
        BiPredicate<Path, BasicFileAttributes> dirs = (p, a) -> a.isDirectory();
        BiPredicate<Path, BasicFileAttributes> named = (p, a) -> p.getFileName().toString().startsWith("f");
        find("all", w, Integer.MAX_VALUE, all);
        find("files", w, Integer.MAX_VALUE, files);
        find("links", w, Integer.MAX_VALUE, links);
        find("directories", w, Integer.MAX_VALUE, dirs);
        find("names", w, Integer.MAX_VALUE, named);
        find("depth 0", w, 0, all);
        find("depth 1", w, 1, all);
        find("depth 2 files", w, 2, files);
        find("a file", w.resolve("a/f"), 5, all);
        find("a file, not matching", w.resolve("a/f"), 5, dirs);
        find("a link", w.resolve("a/lf"), 5, all);
        find("a link to a directory", w.resolve("c/toa"), 5, all);
        find("following", w.resolve("c"), Integer.MAX_VALUE, all, FileVisitOption.FOLLOW_LINKS);
        find("following, directories", w.resolve("c"), Integer.MAX_VALUE, dirs, FileVisitOption.FOLLOW_LINKS);
        find("following, files", w.resolve("c"), Integer.MAX_VALUE, files, FileVisitOption.FOLLOW_LINKS);
        find("following a loop", w.resolve("self"), Integer.MAX_VALUE, all, FileVisitOption.FOLLOW_LINKS);
        find("a dangling link, following", w.resolve("c/dangling"), 5, all, FileVisitOption.FOLLOW_LINKS);
        find("missing", w.resolve("nope"), 5, all);
        find("under a file", w.resolve("a/f/x"), 5, all);
        find("unreadable start", w.resolve("denied/locked"), 5, all);
        find("unreadable inside", w.resolve("denied"), 5, all);
        find("unsearchable inside", w.resolve("unsearchable"), 5, all);
        find("negative depth", w, -1, all);
        find("negative depth, missing", w.resolve("nope"), -1, all);
        find("null start", null, 1, all);
        find("null matcher", w, 1, null);
        find("null option", w, 1, all, (FileVisitOption) null);
        find("two options", w, 1, all, FileVisitOption.FOLLOW_LINKS, FileVisitOption.FOLLOW_LINKS);
        find("a matcher that throws", w.resolve("a"), 5, (p, a) -> {
            if (p.getFileName().toString().equals("g")) {
                throw new IllegalStateException("matcher");
            }
            return true;
        });
        // The attributes a matcher sees.
        try (Stream<Path> found = Files.find(w.resolve("a"), 5, (p, a) -> {
            System.out.println("matcher " + p + " " + Logging.describe(a) + " " + (a.lastModifiedTime() != null)
                    + (a.creationTime() != null) + (a.lastAccessTime() != null));
            return false;
        })) {
            System.out.println("count " + found.count());
        }
        // The stream is lazy, closing it ends the walk, and it can be used once.
        try (Stream<Path> found = Files.find(Path.of("flat"), 5, all)) {
            System.out.println("first " + found.findFirst().isPresent());
        }
        Stream<Path> closed = Files.find(Path.of("flat"), 5, all);
        closed.close();
        call(() -> closed.count());
        Stream<Path> once = Files.find(Path.of("flat"), 5, all);
        once.count();
        call(() -> once.count());
        try (Stream<Path> found = Files.find(Path.of("flat"), 5, all)) {
            System.out.println("spliterator " + found.spliterator().hasCharacteristics(
                    java.util.Spliterator.DISTINCT));
        }
        // Files.walk reports its directory failures the same way as find does.
        walkStream("walk unreadable", w.resolve("denied"));
        walkStream("walk unsearchable", w.resolve("unsearchable"));
    }

    static void walkStream(String label, Path start, FileVisitOption... options) {
        try (Stream<Path> s = Files.walk(start, Integer.MAX_VALUE, options)) {
            System.out.println(label + " " + s.sorted().collect(Collectors.toList()));
        } catch (UncheckedIOException e) {
            System.out.println(label + " !! unchecked " + e.getMessage() + " / " + e.getCause().getClass().getName()
                    + ": " + e.getCause().getMessage());
        } catch (Exception e) {
            System.out.println(label + " !! " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    static void find(String label, Path start, int depth, BiPredicate<Path, BasicFileAttributes> matcher,
            FileVisitOption... options) {
        List<String> found = new ArrayList<>();
        try (Stream<Path> s = Files.find(start, depth, matcher, options)) {
            // The order is the walk's, so it stays as it came.
            s.forEach(p -> found.add(p.toString()));
            System.out.println("find " + label + " -> " + found);
        } catch (NullPointerException e) {
            System.out.println("find " + label + " !! NullPointerException " + found);
        } catch (UncheckedIOException e) {
            System.out.println("find " + label + " !! unchecked " + e.getMessage() + " / "
                    + e.getCause().getClass().getName() + ": " + e.getCause().getMessage() + " " + found);
        } catch (Exception e) {
            System.out.println("find " + label + " !! " + e.getClass().getName() + ": " + e.getMessage() + " "
                    + found);
        }
    }

    /**
     * A link whose target cannot be read, because the directory that holds the target cannot be
     * searched. Following links, the walk reports the link itself, with the link's attributes.
     */
    static void unreadableTargets() {
        Path t = Path.of("t");
        BiPredicate<Path, BasicFileAttributes> all = (p, a) -> true;
        walk("a link into an unsearchable directory, following", t, FOLLOW, Integer.MAX_VALUE, new Logging());
        walk("the link itself as the start, following", t.resolve("lnk"), FOLLOW, Integer.MAX_VALUE, new Logging());
        walk("the same, not following", t, PLAIN, Integer.MAX_VALUE, new Logging());
        find("a link into an unsearchable directory, following", t, Integer.MAX_VALUE, all,
                FileVisitOption.FOLLOW_LINKS);
        find("the link itself as the start, following", t.resolve("lnk"), Integer.MAX_VALUE, all,
                FileVisitOption.FOLLOW_LINKS);
        walkStream("walk, following", t, FileVisitOption.FOLLOW_LINKS);
        walkStream("walk the link itself, following", t.resolve("lnk"), FileVisitOption.FOLLOW_LINKS);
    }

    /**
     * The recursive delete again, but following links, over a tree with a link to a directory
     * outside it. A walk that follows links deletes the entries of the link's target, as on the
     * JVM; the tree left behind is compared with the JVM's.
     */
    static void deletingFollowingLinks() throws IOException {
        Path target = Path.of("fdel");
        Files.walkFileTree(target, FOLLOW, Integer.MAX_VALUE, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                System.out.println("  delete " + file + (attrs.isSymbolicLink() ? " (a link)" : ""));
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                if (exc != null) {
                    throw exc;
                }
                System.out.println("  delete " + dir);
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
        System.out.println("deleted " + Files.notExists(target) + ", the entry of the linked directory stays "
                + Files.exists(Path.of("outside/victim")) + ", the linked directory stays "
                + Files.exists(Path.of("outside")) + ", the file it links to stays "
                + Files.exists(Path.of("keep/precious")));
    }

    /** The recursive delete every program writes, over a tree with links in it. */
    static void deleting() throws IOException {
        Path target = Path.of("del");
        Files.walkFileTree(target, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                if (exc != null) {
                    throw exc;
                }
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
        System.out.println("deleted " + Files.notExists(target) + ", the target of its links stays "
                + Files.exists(Path.of("keep/precious")));
        try {
            Files.walkFileTree(target, new SimpleFileVisitor<>() {
            });
        } catch (NoSuchFileException e) {
            System.out.println("again: " + e.getMessage());
        }
        // The paths a copying walk is handed.
        Path from = Path.of("w/a");
        List<String> copied = new ArrayList<>();
        Files.walkFileTree(from, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                copied.add("dir " + dir.toString().substring(from.toString().length()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                copied.add("file " + file.toString().substring(from.toString().length()));
                return FileVisitResult.CONTINUE;
            }
        });
        System.out.println(copied);
    }
}
