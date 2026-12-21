import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclFileAttributeView;

public class Acls {
    public static void main(String[] args) {
        System.out.println(Files.getFileAttributeView(Path.of("x"), AclFileAttributeView.class));
    }
}
