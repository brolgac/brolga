import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** What Files.list gives for a directory, which a preloaded library makes return a name twice. */
public class ListRepeatedNames {
    public static void main(String[] args) throws IOException {
        Path folder = Files.createTempDirectory("repeated");
        Path twice = Files.createFile(folder.resolve("twice"));
        Path once = Files.createFile(folder.resolve("once"));
        try (var listed = Files.newDirectoryStream(folder)) {
            int entries = 0;
            for (Path path : listed) {
                entries++;
            }
            System.out.println("the directory gave " + entries);
        }
        try (var listed = Files.list(folder)) {
            System.out.println("list gives " + listed.map(path -> path.getFileName().toString()).sorted().toList());
        }
        Files.delete(twice);
        Files.delete(once);
        Files.delete(folder);
    }
}
