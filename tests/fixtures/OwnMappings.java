import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Prints the memory mappings of its own process, as Linux reports them. */
public class OwnMappings {
    public static void main(String[] args) throws IOException {
        for (String line : Files.readString(Path.of("/proc/self/maps")).split("\n")) {
            System.out.println(line);
        }
    }
}
