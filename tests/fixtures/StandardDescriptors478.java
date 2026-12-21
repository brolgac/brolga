import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Prints on a standard stream that was closed when the program started, while a file is open.
 * {@code MODE} names the closed stream, and the other one gets the report.
 */
public class StandardDescriptors478 {
    interface Opener {
        OutputStream open(Path path) throws IOException;
    }

    static void check(Path dir, String name, Opener opener, PrintStream closed, PrintStream report)
            throws IOException {
        Path path = dir.resolve(name);
        try (OutputStream out = opener.open(path)) {
            out.write("first ".getBytes());
            closed.println("printed");
            closed.flush();
            out.write("second".getBytes());
        }
        report.println(name + ": " + Files.readString(path));
        Files.delete(path);
    }

    public static void main(String[] args) throws IOException {
        boolean out = System.getenv("MODE").equals("out");
        PrintStream closed = out ? System.out : System.err;
        PrintStream report = out ? System.err : System.out;
        Path dir = Files.createTempDirectory("descriptors");
        check(dir, "stream", path -> new FileOutputStream(path.toFile()), closed, report);
        check(dir, "append", path -> new FileOutputStream(path.toFile(), true), closed, report);
        check(dir, "files", path -> Files.newOutputStream(path), closed, report);
        check(dir, "new", path -> Files.newOutputStream(path, StandardOpenOption.CREATE_NEW), closed, report);
        Files.delete(dir);
    }
}
