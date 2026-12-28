import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.*;

public class Copies {
    public static void main(String[] a) throws IOException {
        Path dir = Files.createTempDirectory("copies");
        Path src = dir.resolve("src.txt");
        Files.writeString(src, "hello");
        Files.setLastModifiedTime(src, FileTime.fromMillis(1_000_000_000_000L));
        src.toFile().setReadOnly();
        System.out.println("source writable=" + Files.isWritable(src) + " canWrite=" + src.toFile().canWrite());
        Path dst = dir.resolve("dst.txt");
        try {
            Files.copy(src, dst, StandardCopyOption.COPY_ATTRIBUTES);
            System.out.println("copy with attributes: ok, writable=" + Files.isWritable(dst)
                    + " time=" + Files.getLastModifiedTime(dst).toMillis()
                    + " text=" + Files.readString(dst));
        } catch (IOException e) {
            System.out.println("copy with attributes: " + e);
        }
        Path plain = dir.resolve("plain.txt");
        Files.copy(src, plain);
        System.out.println("plain copy: writable=" + Files.isWritable(plain));
        Path sub = Files.createDirectory(dir.resolve("sub"));
        Files.copy(sub, dir.resolve("sub2"), StandardCopyOption.COPY_ATTRIBUTES);
        System.out.println("folder copy with attributes: " + Files.isDirectory(dir.resolve("sub2")));
        Files.setLastModifiedTime(sub, FileTime.fromMillis(1_100_000_000_000L));
        Files.copy(sub, dir.resolve("sub3"), StandardCopyOption.COPY_ATTRIBUTES);
        System.out.println("folder time: " + Files.getLastModifiedTime(dir.resolve("sub3")).toMillis());
        Files.delete(dir.resolve("sub3"));
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            System.out.println("secure stream: " + (stream instanceof SecureDirectoryStream));
            int n = 0;
            for (Path p : stream) {
                n++;
            }
            System.out.println("entries: " + n);
        }
        for (String name : new String[] {"src.txt", "dst.txt", "plain.txt"}) {
            dir.resolve(name).toFile().setWritable(true);
            Files.deleteIfExists(dir.resolve(name));
        }
        Files.delete(dir.resolve("sub"));
        Files.delete(dir.resolve("sub2"));
        Files.delete(dir);
        System.out.println("cleaned: " + !Files.exists(dir));
    }
}
