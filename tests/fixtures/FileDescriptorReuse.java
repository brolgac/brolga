import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.stream.Stream;

/**
 * Opens and closes files many more times than a process may hold descriptors at once. Each round
 * opens a few dozen; FDREUSE_ROUNDS sets how many rounds run.
 */
public class FileDescriptorReuse {
    public static void main(String[] args) throws Exception {
        int rounds = Integer.parseInt(System.getenv().getOrDefault("FDREUSE_ROUNDS", "3000"));
        Path dir = Files.createDirectories(Path.of("fd"));
        Path file = dir.resolve("f.txt");
        Path empty = Files.createDirectories(Path.of("empty"));
        Path copy = Path.of("copy");
        Path moved = Path.of("moved");
        long total = 0;
        int failures = 0;
        for (int i = 0; i < rounds; i++) {
            Files.writeString(file, "line " + i + "\n");
            total += Files.readString(file).length();
            total += Files.readAllBytes(file).length;
            total += Files.readAllLines(file).size();
            try (OutputStream out = new FileOutputStream(file.toFile(), true)) {
                out.write('x');
            }
            try (InputStream in = new FileInputStream("fd/f.txt")) {
                total += in.read();
            }
            try (FileWriter w = new FileWriter("fd/w.txt")) {
                w.write("w");
            }
            try (BufferedReader r = new BufferedReader(new FileReader("fd/w.txt"))) {
                total += r.readLine().length();
            }
            try (InputStream in = Files.newInputStream(file); OutputStream out = Files.newOutputStream(dir.resolve("o"))) {
                out.write(in.read());
            }
            try (Stream<Path> s = Files.list(dir)) {
                total += s.count();
            }
            try (DirectoryStream<Path> s = Files.newDirectoryStream(dir)) {
                for (Path p : s) {
                    total += p.getNameCount();
                }
            }
            total += new File("fd").list().length;
            total += new File("fd/new" + (i % 7)).createNewFile() ? 1 : 0;
            try {
                new FileInputStream("fd/missing").close();
            } catch (FileNotFoundException e) {
                failures++;
            }
            try {
                Files.readString(dir.resolve("missing"));
            } catch (NoSuchFileException e) {
                failures++;
            }
            try (Stream<String> lines = Files.lines(file)) {
                total += lines.count();
            }
            // Never closed, but read to the end.
            total += Files.lines(file).count();
            try (Stream<Path> walk = Files.walk(dir)) {
                total += walk.count();
            }
            // A walk holds nothing open, so one left unclosed costs nothing.
            total += Files.walk(dir).findFirst().get().getNameCount();
            Files.copy(file, copy, StandardCopyOption.COPY_ATTRIBUTES);
            Files.move(copy, moved);
            Files.copy(file, moved, StandardCopyOption.REPLACE_EXISTING);
            total += Files.copy(file, new ByteArrayOutputStream());
            total += Files.copy(new ByteArrayInputStream(new byte[3]), moved, StandardCopyOption.REPLACE_EXISTING);
            Files.copy(empty, copy, StandardCopyOption.COPY_ATTRIBUTES);
            Files.delete(copy);
            Files.delete(Files.createTempFile(dir, "t", null));
            Files.createFile(copy);
            total += Files.getLastModifiedTime(copy).toMillis() > 0 ? 1 : 0;
            Files.delete(copy);
            // A copy that fails after opening both files. NO_SELF_MEM is set where there is no
            // /proc/self/mem to fail it.
            if (System.getenv("NO_SELF_MEM") == null) {
                try {
                    Files.copy(Path.of("/proc/self/mem"), copy);
                } catch (FileSystemException e) {
                    failures++;
                }
            }
            Files.delete(moved);
        }
        System.out.println("total " + total + " failures " + failures);
    }
}
