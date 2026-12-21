import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.spi.FileSystemProvider;

public class DefaultFileSystem412 {
    public static void main(String[] args) throws Exception {
        FileSystem fs = FileSystems.getDefault();
        System.out.println(fs.getSeparator() + " " + fs.isOpen() + " " + fs.isReadOnly());
        System.out.println(fs.getPath("a", "b").equals(Path.of("a/b")));
        System.out.println(Path.of("a").getFileSystem() == fs);
        System.out.println(fs.provider().getScheme());
        System.out.println("installed=" + FileSystemProvider.installedProviders().contains(fs.provider()));
        System.out.println("root=" + fs.getRootDirectories().iterator().next());
        System.out.println("basic=" + fs.supportedFileAttributeViews().contains("basic"));
        try {
            fs.close();
        } catch (Exception e) {
            System.out.println(e.getClass().getSimpleName() + ":" + e.getMessage());
        }

        String[] names = {"", ".", "..", "a", "a/b", "a/..", "../a", "/", "/a", "/a/.."};
        for (String left : names) {
            for (String right : names) {
                try {
                    System.out.println("rel " + left + "|" + right + "="
                            + Path.of(left).relativize(Path.of(right)));
                } catch (Exception e) {
                    System.out.println("rel " + left + "|" + right + "!"
                            + e.getClass().getSimpleName() + ":" + e.getMessage());
                }
            }
        }

        String[] patterns = {"", "*", "**", "?", "[a-z]", "[!a]", "{a,b}",
                "{a,{b,c}}", "\\*", "[", "{", "a\\", "[z-a]", "foo/**/bar",
                "*.txt", "a?b", "{foo,bar}/**", "[!0-9]*", "[]", "[a-]", "[a/b]",
                "[\\]", "{a,b", "[abc"};
        String[] paths = {"", ".a", "a", "b", "a/b", "foo/bar", "foo/x/bar", "x.txt",
                "-", "\\", "]"};
        for (String pattern : patterns) {
            try {
                var matcher = fs.getPathMatcher("glob:" + pattern);
                StringBuilder result = new StringBuilder();
                for (String path : paths) {
                    result.append(matcher.matches(Path.of(path)) ? '1' : '0');
                }
                System.out.println("glob " + pattern + "=" + result);
            } catch (Exception e) {
                System.out.println("glob " + pattern + "!" + e.getClass().getSimpleName()
                        + ":" + e.getMessage().replace('\n', '|'));
            }
        }
        String[] pieces = {"a", "*", "**", "?", "[a-z]", "[!a]", "{a,b}",
                "\\*", ".", "/"};
        for (String first : pieces) {
            for (String second : pieces) {
                String pattern = first + second;
                try {
                    var matcher = fs.getPathMatcher("glob:" + pattern);
                    StringBuilder result = new StringBuilder();
                    for (String path : paths) {
                        result.append(matcher.matches(Path.of(path)) ? '1' : '0');
                    }
                    System.out.println("grid " + pattern + "=" + result);
                } catch (Exception e) {
                    System.out.println("grid " + pattern + "!" + e.getClass().getSimpleName()
                            + ":" + e.getMessage().replace('\n', '|'));
                }
            }
        }
        System.out.println("regex=" + fs.getPathMatcher("regex:a.*").matches(Path.of("abc")));
        try {
            fs.getPathMatcher("unknown:x");
        } catch (Exception e) {
            System.out.println("unknown=" + e.getClass().getSimpleName() + ":" + e.getMessage());
        }

        Path dir = Files.createTempDirectory("default-fs-");
        Files.writeString(dir.resolve("a.txt"), "a");
        Files.writeString(dir.resolve("b.bin"), "b");
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.txt")) {
            for (Path entry : stream) {
                System.out.println("stream=" + entry.getFileName());
            }
            try {
                stream.iterator();
            } catch (Exception e) {
                System.out.println("twice=" + e.getClass().getSimpleName() + ":" + e.getMessage());
            }
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, entry -> {
            throw new IOException("filter failed");
        })) {
            try {
                stream.iterator().hasNext();
            } catch (Exception e) {
                System.out.println("filter=" + e.getClass().getSimpleName() + ":" + e.getMessage());
            }
        }
        Files.delete(dir.resolve("a.txt"));
        Files.delete(dir.resolve("b.bin"));
        Files.delete(dir);
    }
}
