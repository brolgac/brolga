import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** Creation times, and changes through an open folder, where systems differ. */
public class FileAttributes548 {
    interface Step {
        void run() throws IOException;
    }

    static void step(String name, Step step) {
        try {
            step.run();
            System.out.println(name + ": ok");
        } catch (IOException e) {
            System.out.println(name + ": " + e.getClass().getSimpleName() + " " + e.getMessage());
        }
    }

    static void created(String name, Path path, LinkOption... options) throws IOException {
        BasicFileAttributes a = Files.readAttributes(path, BasicFileAttributes.class, options);
        long nanos = a.creationTime().to(TimeUnit.NANOSECONDS);
        System.out.println(name + ": whole seconds " + (nanos % 1_000_000_000L == 0)
                + ", as modified " + (a.creationTime().to(TimeUnit.SECONDS) == a.lastModifiedTime().to(TimeUnit.SECONDS))
                + ", epoch " + (nanos == 0));
    }

    static String mode(Path path, LinkOption... options) throws IOException {
        return PosixFilePermissions.toString(Files.getPosixFilePermissions(path, options));
    }

    public static void main(String[] args) throws IOException {
        Path folder = Files.createTempDirectory("attributes");
        Path file = Files.createFile(folder.resolve("file"));
        Files.setLastModifiedTime(file, FileTime.from(1_500_000_000_123_456_789L, TimeUnit.NANOSECONDS));
        created("moved back", file);
        System.out.println(Files.getLastModifiedTime(file));
        Files.setLastModifiedTime(file, FileTime.from(4_000_000_000L, TimeUnit.SECONDS));
        created("moved on", file);
        Path link = Files.createSymbolicLink(folder.resolve("link"), Path.of("file"));
        created("link", link);
        created("device", Path.of("/dev/null"));

        Path shut = Files.createFile(folder.resolve("shut"));
        Files.setPosixFilePermissions(shut, Set.of());
        created("unreadable", shut);

        Set<PosixFilePermission> some = PosixFilePermissions.fromString("rwxr-x---");
        try (SecureDirectoryStream<Path> open = (SecureDirectoryStream<Path>) Files.newDirectoryStream(folder)) {
            for (String name : new String[] {"shut", "link", "", "missing"}) {
                step("change '" + name + "' itself", () -> open.getFileAttributeView(Path.of(name),
                        PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS).setPermissions(some));
                step("read '" + name + "'", () -> open.getFileAttributeView(Path.of(name),
                        PosixFileAttributeView.class).readAttributes());
            }
            Files.createDirectory(folder.resolve("sub"));
            step("delete a folder as a file", () -> open.deleteFile(Path.of("sub")));
        }
        System.out.println(mode(folder) + " " + mode(shut) + " " + mode(file) + " "
                + mode(link, LinkOption.NOFOLLOW_LINKS));
        for (String name : new String[] {"file", "link", "shut", "sub", ""}) {
            Files.delete(folder.resolve(name));
        }
    }
}
