import java.nio.file.Files;
import java.nio.file.Path;

public class ContentTypeTable {
    public static void main(String[] args) throws Exception {
        System.out.println(Files.probeContentType(Path.of("x.php")));
    }
}
