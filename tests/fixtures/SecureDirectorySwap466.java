import java.nio.file.*;
import java.nio.file.attribute.*;
import java.util.*;

public class SecureDirectorySwap466 {
    // Set where there is no /proc/self/fd to list. Every count is then empty.
    static final boolean UNLISTED = System.getenv("NO_DESCRIPTOR_LIST") != null;

    static long descriptors(Path root) throws Exception {
        if (UNLISTED) {
            return 0;
        }
        String prefix = root.toString() + "/";
        long count = 0;
        try (var entries = Files.list(Path.of("/proc/self/fd"))) {
            for (Path fd : entries.toList()) {
                try {
                    String target = Files.readSymbolicLink(fd).toString();
                    if (target.equals(root.toString()) || target.startsWith(prefix)) {
                        count++;
                    }
                } catch (NoSuchFileException ignored) {
                    // The descriptor used to list /proc/self/fd can close before this read.
                }
            }
        }
        return count;
    }

    static Map<String, String> rawDescriptors() throws Exception {
        Map<String, String> targets = new TreeMap<>();
        if (UNLISTED) {
            return targets;
        }
        try (var entries = Files.list(Path.of("/proc/self/fd"))) {
            for (Path fd : entries.toList()) {
                try {
                    targets.put(fd.getFileName().toString(), Files.readSymbolicLink(fd).toString());
                } catch (NoSuchFileException ignored) {
                    targets.put(fd.getFileName().toString(), "closed probe descriptor");
                }
            }
        }
        return targets;
    }

    static void checkRaw(Map<String, String> before, Map<String, String> after) {
        if (before.size() != after.size()) {
            System.err.println("descriptor totals changed: before=" + before.size() + " " + before
                    + ", after=" + after.size() + " " + after);
        }
    }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("sds-swap-");
        Path outside = Files.createDirectory(root.resolve("outside"));
        Files.writeString(outside.resolve("file"), "outside");
        Files.createDirectory(outside.resolve("empty"));
        Path source = Files.createDirectory(root.resolve("source"));
        Path target = Files.createDirectory(root.resolve("target"));
        Files.writeString(source.resolve("file"), "inside");
        Files.createDirectory(source.resolve("empty"));
        Files.writeString(outside.resolve("destination"), "outside");
        long before = descriptors(root);
        Map<String, String> rawBefore = rawDescriptors();
        try (var from = (SecureDirectoryStream<Path>) Files.newDirectoryStream(source);
                var to = (SecureDirectoryStream<Path>) Files.newDirectoryStream(target)) {
            Files.move(source, root.resolve("source-moved"));
            Files.move(target, root.resolve("target-moved"));
            Files.createSymbolicLink(source, outside);
            Files.createSymbolicLink(target, outside);
            from.deleteDirectory(Path.of("empty"));
            System.out.println("delete-dir-inside=" + !Files.exists(root.resolve("source-moved/empty")));
            System.out.println("delete-dir-outside=" + Files.exists(outside.resolve("empty")));
            var attrs = from.getFileAttributeView(Path.of("file"), PosixFileAttributeView.class);
            var owner = from.getFileAttributeView(Path.of("file"), FileOwnerAttributeView.class);
            System.out.println("owner=" + owner.getOwner().equals(attrs.getOwner()));
            attrs.setOwner(attrs.getOwner());
            attrs.setGroup(attrs.readAttributes().group());
            var beforeOutside = Files.getLastModifiedTime(outside.resolve("file"));
            attrs.setTimes(FileTime.fromMillis(1234000), null, null);
            System.out.println("time-inside=" + (Files.getLastModifiedTime(root.resolve("source-moved/file"))
                    .toMillis() == 1234000));
            System.out.println("time-outside=" + Files.getLastModifiedTime(outside.resolve("file")).equals(beforeOutside));
            var outsidePerms = Files.getPosixFilePermissions(outside.resolve("file"));
            attrs.setPermissions(Set.of(PosixFilePermission.OWNER_READ));
            System.out.println("perms-inside=" + Files.getPosixFilePermissions(root.resolve("source-moved/file"))
                    .equals(Set.of(PosixFilePermission.OWNER_READ)));
            System.out.println("perms-outside=" + Files.getPosixFilePermissions(outside.resolve("file")).equals(outsidePerms));
            var self = from.getFileAttributeView(BasicFileAttributeView.class);
            var outsideDirTime = Files.getLastModifiedTime(outside);
            self.setTimes(FileTime.fromMillis(2345000), null, null);
            System.out.println("self-time=" + (Files.getLastModifiedTime(root.resolve("source-moved"))
                    .toMillis() == 2345000));
            System.out.println("self-outside=" + Files.getLastModifiedTime(outside).equals(outsideDirTime));
            attrs.setPermissions(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
            from.move(Path.of("file"), to, Path.of("destination"));
            System.out.println("move-inside=" + Files.exists(root.resolve("target-moved/destination")));
            System.out.println("move-outside=" + Files.readString(outside.resolve("destination")));
            System.out.println("move-source-outside=" + Files.readString(outside.resolve("file")));
            to.close();
            try { from.move(Path.of("file"), to, Path.of("x")); }
            catch (Exception e) { System.out.println("closed-target=" + e.getClass().getSimpleName()); }
        }
        long after = descriptors(root);
        checkRaw(rawBefore, rawDescriptors());
        System.out.println("descriptors=" + (after == before));
        Files.delete(source);
        Files.delete(target);
        Files.delete(root.resolve("target-moved/destination"));
        Files.delete(root.resolve("source-moved"));
        Files.delete(root.resolve("target-moved"));
        Files.delete(outside.resolve("file"));
        Files.delete(outside.resolve("destination"));
        Files.delete(outside.resolve("empty"));
        Files.delete(outside);
        Files.delete(root);
    }
}
