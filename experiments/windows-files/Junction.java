import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;

public class Junction {
    public static void main(String[] a) throws Exception {
        Path dir = Path.of(a[0]);
        Path real = dir.resolve("real");
        Path tree = dir.resolve("tree");
        Path link = tree.resolve("link");
        System.out.println("isSymbolicLink=" + Files.isSymbolicLink(link)
                + " isDirectory=" + Files.isDirectory(link)
                + " isDirectoryNoFollow=" + Files.isDirectory(link, LinkOption.NOFOLLOW_LINKS));
        BasicFileAttributes at = Files.readAttributes(link, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        System.out.println("nofollow: dir=" + at.isDirectory() + " link=" + at.isSymbolicLink()
                + " other=" + at.isOther() + " regular=" + at.isRegularFile());
        List<String> seen = new ArrayList<>();
        Files.walkFileTree(tree, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes x) {
                seen.add("pre " + tree.relativize(d)); return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path f, BasicFileAttributes x) {
                seen.add("file " + tree.relativize(f).toString().replace('\\', '/') + " other=" + x.isOther() + " dir=" + x.isDirectory());
                return FileVisitResult.CONTINUE;
            }
        });
        Collections.sort(seen);
        System.out.println("walk: " + seen);
        try (var s = Files.list(link)) {
            System.out.println("list through: " + s.count());
        }
        // Delete the tree as a recursive delete does, never following.
        Files.walkFileTree(tree, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult visitFile(Path f, BasicFileAttributes x) throws IOException {
                Files.delete(f); return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path d, IOException e) throws IOException {
                Files.delete(d); return FileVisitResult.CONTINUE;
            }
        });
        System.out.println("tree gone=" + !Files.exists(tree) + " target kept=" + Files.exists(real.resolve("kept.txt")));
    }
}
