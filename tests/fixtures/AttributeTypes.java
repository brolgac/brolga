import java.io.IOException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileOwnerAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.util.List;
import java.util.Set;

/** Which attribute interfaces the objects of the file API implement, as {@code instanceof} sees them. */
public class AttributeTypes {
    static String kinds(Object o) {
        return (o instanceof BasicFileAttributeView ? "basic-view " : "")
                + (o instanceof FileOwnerAttributeView ? "owner-view " : "")
                + (o instanceof PosixFileAttributeView ? "posix-view " : "")
                + (o instanceof BasicFileAttributes ? "basic " : "")
                + (o instanceof PosixFileAttributes ? "posix " : "");
    }

    /** What an attribute view reads, and what a walk hands to a visitor, by their types. */
    static void show(Path root, Path file) throws IOException {
        var basic = Files.getFileAttributeView(file, BasicFileAttributeView.class);
        var posix = Files.getFileAttributeView(file, PosixFileAttributeView.class);
        var owner = Files.getFileAttributeView(file, FileOwnerAttributeView.class);
        System.out.println("basic view is " + kinds(basic) + "and reads " + kinds(basic.readAttributes()));
        System.out.println("posix view is " + kinds(posix) + "and reads " + kinds(posix.readAttributes()));
        System.out.println("owner view is " + kinds(owner));
        System.out.println("read as basic " + kinds(Files.readAttributes(file, BasicFileAttributes.class)));
        System.out.println("read as posix " + kinds(Files.readAttributes(file, PosixFileAttributes.class)));
        for (Set<FileVisitOption> options
                : List.of(Set.<FileVisitOption>of(), Set.of(FileVisitOption.FOLLOW_LINKS))) {
            Files.walkFileTree(root, options, 2, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attributes) {
                    System.out.println("directory " + kinds(attributes) + attributes.isDirectory());
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path path, BasicFileAttributes attributes) {
                    System.out.println("file " + kinds(attributes) + attributes.size() + " "
                            + attributes.isRegularFile() + " " + (attributes.fileKey() != null));
                    return FileVisitResult.CONTINUE;
                }
            });
        }
        try (var found = Files.find(root, 2, (path, attributes) -> {
            System.out.println("find " + kinds(attributes));
            return true;
        })) {
            System.out.println(found.count());
        }
    }

    public static void main(String[] args) throws IOException {
        Path root = Files.createTempDirectory("attribute-types");
        Path dir = Files.createDirectory(root.resolve("dir"));
        Path file = Files.writeString(root.resolve("file"), "text");
        show(root, file);
        Files.delete(file);
        Files.delete(dir);
        Files.delete(root);
    }
}
