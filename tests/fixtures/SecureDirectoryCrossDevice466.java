import java.nio.file.*;

public class SecureDirectoryCrossDevice466 {
    static void move(SecureDirectoryStream<Path> from, SecureDirectoryStream<Path> to, Path name) {
        try {
            from.move(name, to, Path.of("g"));
            System.out.println(name + "=ok");
        } catch (Exception e) {
            System.out.println(name + "=" + e.getClass().getSimpleName() + ":" + e.getMessage());
        }
    }

    public static void main(String[] args) throws Exception {
        Path otherRoot = Path.of("/dev/shm");
        if (!Files.isDirectory(otherRoot)) {
            System.out.println("cross-device=skip");
            return;
        }
        Path source = Files.createTempDirectory("sds-cross-");
        Path target;
        try {
            target = Files.createTempDirectory(otherRoot, "sds-cross-");
        } catch (java.io.IOException e) {
            Files.delete(source);
            System.out.println("cross-device=skip");
            return;
        }
        if (Files.getAttribute(source, "unix:dev").equals(Files.getAttribute(target, "unix:dev"))) {
            Files.delete(source);
            Files.delete(target);
            System.out.println("cross-device=skip");
            return;
        }
        Files.writeString(source.resolve("f"), "x");
        Files.createDirectory(source.resolve("dir"));
        try (var from = (SecureDirectoryStream<Path>) Files.newDirectoryStream(source);
                var to = (SecureDirectoryStream<Path>) Files.newDirectoryStream(target)) {
            move(from, to, Path.of("f"));
            move(from, to, Path.of("dir"));
            System.out.println("source-kept=" + Files.exists(source.resolve("f")));
            System.out.println("target-empty=" + !Files.exists(target.resolve("g")));
        }
        Files.delete(source.resolve("f"));
        Files.delete(source.resolve("dir"));
        Files.delete(source);
        Files.delete(target);
    }
}
