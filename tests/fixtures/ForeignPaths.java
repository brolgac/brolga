import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.CopyOption;
import java.nio.file.FileSystem;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.attribute.FileOwnerAttributeView;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** A program's own {@code Path} class, given to the methods of the default file system. */
public class ForeignPaths {
    interface OwnAttributes extends BasicFileAttributes {
    }

    interface Op {
        Object run() throws Exception;
    }

    /** Says it belongs to the default file system, and answers everything from a path of it. */
    static final class Other implements Path {
        final Path path;

        Other(Path path) {
            this.path = path;
        }

        @Override public FileSystem getFileSystem() { return path.getFileSystem(); }
        @Override public boolean isAbsolute() { return path.isAbsolute(); }
        @Override public Path getRoot() { return path.getRoot(); }
        @Override public Path getFileName() { return path.getFileName(); }
        @Override public Path getParent() { return path.getParent(); }
        @Override public int getNameCount() { return path.getNameCount(); }
        @Override public Path getName(int index) { return path.getName(index); }
        @Override public Path subpath(int from, int to) { return path.subpath(from, to); }
        @Override public boolean startsWith(Path other) { return path.startsWith(other); }
        @Override public boolean endsWith(Path other) { return path.endsWith(other); }
        @Override public Path normalize() { return path.normalize(); }
        @Override public Path resolve(Path other) { return path.resolve(other); }
        @Override public Path relativize(Path other) { return path.relativize(other); }
        @Override public URI toUri() { throw new UnsupportedOperationException(); }
        @Override public Path toAbsolutePath() { return path.toAbsolutePath(); }
        @Override public Path toRealPath(LinkOption... options) throws IOException { return path.toRealPath(options); }
        @Override public WatchKey register(WatchService w, WatchEvent.Kind<?>[] k, WatchEvent.Modifier... m) {
            throw new UnsupportedOperationException();
        }
        @Override public int compareTo(Path other) { return path.compareTo(other); }
        @Override public String toString() { return path.toString(); }
    }

    static Path root;

    static void show(String what, Op op) {
        String outcome;
        try {
            Object result = op.run();
            outcome = result instanceof Path path
                    ? (path instanceof Other ? "foreign " : "") + path.toString().replace(root.toString(), "ROOT")
                    : String.valueOf(result);
        } catch (Throwable e) {
            outcome = "!! " + e.getClass().getName();
        }
        System.out.println(what + ": " + outcome);
    }

    static void pathMethods(Path file, Path foreign) {
        show("resolve", () -> Path.of("x").resolve(foreign));
        show("resolve on the root", () -> Path.of("/").resolve(new Other(Path.of("a"))));
        show("resolveSibling", () -> file.resolveSibling(new Other(Path.of("a"))));
        show("relativize", () -> file.relativize(foreign));
        show("startsWith", () -> file.startsWith(foreign));
        show("endsWith", () -> file.endsWith(foreign));
        show("equals", () -> file.equals(foreign));
        show("compareTo", () -> file.compareTo(foreign));
        show("resolve null", () -> file.resolve((Path) null));
        show("relativize null", () -> file.relativize(null));
        show("startsWith null", () -> file.startsWith((Path) null));
        show("endsWith null", () -> file.endsWith((Path) null));
        show("compareTo null", () -> file.compareTo(null));
        show("resolve from it", () -> foreign.resolve("a"));
        show("toFile", () -> foreign.toFile().getName());
        show("iterator", () -> foreign.iterator().next());
    }

    static void reads(Path file, Path foreign, Path dir) {
        show("exists", () -> Files.exists(foreign));
        show("notExists", () -> Files.notExists(foreign));
        show("exists without following", () -> Files.exists(foreign, LinkOption.NOFOLLOW_LINKS));
        show("isDirectory", () -> Files.isDirectory(foreign));
        show("isRegularFile", () -> Files.isRegularFile(foreign));
        show("isSymbolicLink", () -> Files.isSymbolicLink(foreign));
        show("isReadable", () -> Files.isReadable(foreign));
        show("isWritable", () -> Files.isWritable(foreign));
        show("isExecutable", () -> Files.isExecutable(foreign));
        show("isHidden", () -> Files.isHidden(foreign));
        show("size", () -> Files.size(foreign));
        show("readString", () -> Files.readString(foreign));
        show("readAllBytes", () -> Files.readAllBytes(foreign).length);
        show("readAllLines", () -> Files.readAllLines(foreign));
        show("newInputStream", () -> Files.newInputStream(foreign).read());
        show("newBufferedReader", () -> Files.newBufferedReader(foreign).readLine());
        show("lines", () -> Files.lines(foreign).count());
        show("readAttributes", () -> Files.readAttributes(foreign, BasicFileAttributes.class).size());
        show("readAttributes by name", () -> Files.readAttributes(foreign, "size"));
        show("getAttribute", () -> Files.getAttribute(foreign, "size"));
        show("getLastModifiedTime", () -> Files.getLastModifiedTime(foreign) != null);
        show("getOwner", () -> Files.getOwner(foreign) != null);
        show("getPosixFilePermissions", () -> Files.getPosixFilePermissions(foreign).size());
        show("basic view", () -> Files.getFileAttributeView(foreign, BasicFileAttributeView.class).name());
        show("posix view", () -> Files.getFileAttributeView(foreign, PosixFileAttributeView.class).name());
        show("owner view", () -> Files.getFileAttributeView(foreign, FileOwnerAttributeView.class).name());
        show("view of another type", () -> Files.getFileAttributeView(foreign, FileAttributeView.class));
        show("attributes of another type", () -> Files.readAttributes(foreign, OwnAttributes.class));
        show("readAttributes of an unknown name", () -> Files.readAttributes(foreign, "nothing:*"));
        show("isSameFile", () -> Files.isSameFile(file, foreign));
        show("isSameFile the other way", () -> Files.isSameFile(foreign, file));
        show("isSameFile of one", () -> Files.isSameFile(foreign, foreign));
        show("isSameFile of a missing one", () -> Files.isSameFile(root.resolve("made"), foreign));
        show("isSameFile null", () -> Files.isSameFile(file, null));
        show("probeContentType", () -> Files.probeContentType(new Other(Path.of("a.txt"))));
        show("getFileStore", () -> Files.getFileStore(foreign) != null);
        show("readSymbolicLink", () -> Files.readSymbolicLink(foreign));
        show("list", () -> Files.list(dir).count());
        show("walk", () -> Files.walk(dir).count());
        show("find", () -> Files.find(dir, 1, (p, a) -> true).count());
        show("newDirectoryStream", () -> Files.newDirectoryStream(dir).iterator().hasNext());
        show("newDirectoryStream with a glob", () -> Files.newDirectoryStream(dir, "*").iterator().hasNext());
        show("newDirectoryStream with a bad glob", () -> Files.newDirectoryStream(dir, "[").iterator().hasNext());
        show("walkFileTree", () -> Files.walkFileTree(dir, new SimpleFileVisitor<Path>() { }));
        show("walkFileTree that goes on", () -> Files.walkFileTree(dir, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFileFailed(Path path, IOException e) {
                System.out.println("failed " + e.getClass().getName());
                return FileVisitResult.CONTINUE;
            }
        }));
    }

    static void changes(Path file, Path foreign, Path dir) {
        Path made = new Other(root.resolve("made"));
        show("copy to it", () -> Files.copy(file, made));
        show("copy from it", () -> Files.copy(foreign, root.resolve("made")));
        show("copy a missing one to it", () -> Files.copy(root.resolve("missing"), made));
        show("move a missing one to it", () -> Files.move(root.resolve("missing"), made));
        show("link a missing one to it", () -> Files.createLink(made, root.resolve("missing")));
        show("copy with an unknown option", () -> Files.copy(file, made, StandardCopyOption.ATOMIC_MOVE));
        show("copy onto itself", () -> Files.copy(file, foreign, StandardCopyOption.REPLACE_EXISTING));
        show("copy a stream to it", () -> Files.copy(new ByteArrayInputStream(new byte[3]), made));
        show("copy it to a stream", () -> Files.copy(foreign, new ByteArrayOutputStream()));
        show("move to it", () -> Files.move(file, made));
        show("move from it", () -> Files.move(foreign, root.resolve("made")));
        show("move at once", () -> Files.move(file, made, new CopyOption[] {StandardCopyOption.ATOMIC_MOVE}));
        show("write", () -> Files.write(made, new byte[] {1}));
        show("write lines", () -> Files.write(made, List.of("a")));
        show("writeString", () -> Files.writeString(made, "a", StandardCharsets.UTF_8));
        show("newOutputStream", () -> Files.newOutputStream(made, StandardOpenOption.CREATE) != null);
        show("newBufferedWriter", () -> Files.newBufferedWriter(made) != null);
        show("createFile", () -> Files.createFile(made));
        show("createDirectory", () -> Files.createDirectory(made));
        show("createDirectories", () -> Files.createDirectories(made));
        show("createTempFile", () -> Files.deleteIfExists(Files.createTempFile(dir, "a", "b")));
        show("createTempDirectory", () -> Files.deleteIfExists(Files.createTempDirectory(dir, "a")));
        show("createSymbolicLink at it", () -> Files.createSymbolicLink(made, file));
        show("createSymbolicLink to it", () -> Files.createSymbolicLink(root.resolve("made"), foreign));
        show("createSymbolicLink over a file", () -> Files.createSymbolicLink(file, foreign));
        show("createFile with a wrong attribute", () -> Files.createFile(made, PosixFilePermissions.asFileAttribute(null)));
        show("createLink at it", () -> Files.createLink(made, file));
        show("createLink to it", () -> Files.createLink(root.resolve("made"), foreign));
        show("setLastModifiedTime", () -> Files.setLastModifiedTime(foreign, FileTime.fromMillis(0)));
        show("setPosixFilePermissions", () -> Files.setPosixFilePermissions(foreign, PosixFilePermissions.fromString("rwxrwxrwx")));
        show("setOwner", () -> Files.setOwner(foreign, Files.getOwner(file)));
        show("setAttribute", () -> Files.setAttribute(foreign, "lastModifiedTime", FileTime.fromMillis(0)));
        show("delete", () -> {
            Files.delete(foreign);
            return "deleted";
        });
        show("deleteIfExists", () -> Files.deleteIfExists(foreign));
        show("secure stream", () -> {
            try (var stream = (SecureDirectoryStream<Path>) Files.newDirectoryStream(root)) {
                stream.deleteFile(new Other(Path.of("file")));
            }
            return "deleted";
        });
    }

    public static void main(String[] args) throws IOException {
        root = Files.createTempDirectory("foreign-paths");
        Path file = Files.writeString(root.resolve("file"), "text");
        Path dir = Files.createDirectory(root.resolve("dir"));
        Path foreign = new Other(file);
        pathMethods(file, foreign);
        reads(file, foreign, new Other(dir));
        changes(file, foreign, new Other(dir));
        // Nothing above may have changed a file.
        TreeSet<String> left = new TreeSet<>();
        try (var paths = Files.walk(root)) {
            paths.forEach(path -> left.add(root.relativize(path).toString()));
        }
        System.out.println(left + " " + Files.readString(file) + " " + (Files.getLastModifiedTime(file).toMillis() > 0)
);
        Files.delete(file);
        Files.delete(dir);
        Files.delete(root);
    }
}
