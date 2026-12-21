import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;

/**
 * Uses files and folders in a program with a shutdown hook that started with a standard stream
 * closed, which {@code MODE} names.
 */
public class StandardDescriptorsHooked478 {
    static void print(Path dir) throws IOException {
        Path path = dir.resolve("file");
        try (var out = Files.newOutputStream(path)) {
            out.write("first ".getBytes());
            System.out.println("printed");
            System.out.flush();
            out.write("second".getBytes());
        }
        System.err.println(Files.readString(path));
        Files.delete(path);
    }

    /** Closes standard input between opening two folders, then deletes in the first. */
    static void delete(Path dir) throws IOException {
        Path mine = Files.createDirectory(dir.resolve("mine"));
        Path other = Files.createDirectory(dir.resolve("other"));
        Files.writeString(mine.resolve("file"), "x");
        Files.writeString(other.resolve("file"), "x");
        try (DirectoryStream<Path> first = Files.newDirectoryStream(mine)) {
            try {
                new FileInputStream(FileDescriptor.in).close();
            } catch (IOException e) {
                // Standard input was never open, so there is nothing to close.
            }
            try (DirectoryStream<Path> second = Files.newDirectoryStream(other)) {
                ((SecureDirectoryStream<Path>) first).deleteFile(Path.of("file"));
            }
        }
        System.out.println("mine=" + Files.exists(mine.resolve("file")) + " other="
                + Files.exists(other.resolve("file")));
        Files.deleteIfExists(mine.resolve("file"));
        Files.deleteIfExists(other.resolve("file"));
        Files.delete(mine);
        Files.delete(other);
    }

    public static void main(String[] args) throws IOException {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> System.err.println("hook")));
        Path dir = Files.createTempDirectory("descriptors");
        if (System.getenv("MODE").equals("out")) {
            print(dir);
        } else {
            delete(dir);
        }
        Files.delete(dir);
    }
}
