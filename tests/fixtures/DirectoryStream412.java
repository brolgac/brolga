import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.Map;
import java.util.TreeMap;

public class DirectoryStream412 {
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
        Path dir = Files.createTempDirectory("directory-stream-");
        Files.writeString(dir.resolve("a"), "a");
        Files.writeString(dir.resolve("b"), "b");
        long before = descriptors(dir);
        Map<String, String> rawBefore = rawDescriptors();
        try (var unrelated = new FileInputStream("/dev/null")) {
            System.out.println("unrelated-ignored=" + (descriptors(dir) == before));
        }
        DirectoryStream<Path> stream = Files.newDirectoryStream(dir);
        System.out.println("open=" + (descriptors(dir) > before));
        Iterator<Path> it = stream.iterator();
        int count = 0;
        while (it.hasNext()) {
            it.next();
            count++;
        }
        System.out.println("count=" + count);
        System.out.println("after-end-open=" + (descriptors(dir) > before));
        try {
            stream.iterator();
        } catch (Exception e) {
            System.out.println("twice=" + e.getClass().getSimpleName() + ":" + e.getMessage());
        }
        stream.close();
        long afterClose = descriptors(dir);
        checkRaw(rawBefore, rawDescriptors());
        System.out.println("closed=" + (afterClose == before));

        DirectoryStream<Path> filtered = Files.newDirectoryStream(dir, entry -> {
            throw new IOException("filter failed");
        });
        try {
            filtered.iterator().hasNext();
        } catch (Exception e) {
            System.out.println("filter=" + e.getClass().getSimpleName() + ":" + e.getCause());
        }
        System.out.println("filter-closed=" + (descriptors(dir) == before));
        filtered.close();
        long afterFilterClose = descriptors(dir);
        checkRaw(rawBefore, rawDescriptors());
        System.out.println("filter-close-releases=" + (afterFilterClose == before));

        Path other = Files.createTempDirectory("directory-stream-other-");
        Files.createFile(other.resolve("other"));
        @SuppressWarnings("unchecked")
        DirectoryStream<Path>[] streams = new DirectoryStream[2];
        streams[0] = Files.newDirectoryStream(dir, entry -> {
            streams[0].close();
            streams[1] = Files.newDirectoryStream(other);
            return false;
        });
        System.out.println("filter-closed-has-next=" + streams[0].iterator().hasNext());
        int otherCount = 0;
        for (Path ignored : streams[1]) {
            otherCount++;
        }
        System.out.println("other-count=" + otherCount);
        streams[1].close();
        Files.delete(other.resolve("other"));
        Files.delete(other);

        Files.delete(dir.resolve("a"));
        Files.delete(dir.resolve("b"));
        Files.delete(dir);
    }
}
