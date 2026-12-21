import java.nio.file.*;
import java.nio.file.attribute.*;
import java.util.*;

public class SecureClosingSet466 {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("sds-closing-");
        Files.writeString(dir.resolve("file"), "x");
        try (var stream = (SecureDirectoryStream<Path>) Files.newDirectoryStream(dir)) {
            var view = stream.getFileAttributeView(Path.of("file"), PosixFileAttributeView.class);
            Set<PosixFilePermission> permissions = new AbstractSet<>() {
                public Iterator<PosixFilePermission> iterator() {
                    try {
                        stream.close();
                    } catch (java.io.IOException e) {
                        throw new RuntimeException(e);
                    }
                    return Set.of(PosixFilePermission.OWNER_READ).iterator();
                }
                public int size() { return 1; }
            };
            try {
                view.setPermissions(permissions);
                System.out.println("unexpected success");
            } catch (ClosedDirectoryStreamException e) {
                System.out.println("closed");
            }
        }
        Files.delete(dir.resolve("file"));
        Files.delete(dir);
    }
}
