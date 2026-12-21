// File APIs that are not here yet: URI conversion.
import java.nio.file.Path;

public class FileSystem {
    public static void main(String[] args) {
        System.out.println(Path.of("data.bin").toUri());
    }
}
