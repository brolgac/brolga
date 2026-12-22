import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Shared by the probes for issue 526. Facts print one a line, sorted by name. Folder paths, the home
 * folder and the user name are replaced before anything is printed.
 */
final class MacProbe {
    static final boolean MAC = System.getProperty("os.name").startsWith("Mac");

    private static final Map<String, String> FACTS = new TreeMap<>();
    private static final Map<String, String> MASKS = new LinkedHashMap<>();
    private static final long START = System.nanoTime();

    private MacProbe() {
    }

    interface Section {
        void run() throws Exception;
    }

    interface Body {
        Object run() throws Throwable;
    }

    /** A new folder under {@code parent}, printed as {@code label}. */
    static Path root(String parent, String label) throws IOException {
        Path root = Files.createTempDirectory(Path.of(parent).toRealPath(), "p").toRealPath();
        MASKS.put(root.toString(), label);
        return root;
    }

    static void fact(String name, Object value) {
        FACTS.put(name, clean(value));
    }

    /** Records what {@code body} returns, or what it throws, waiting at most ten seconds. */
    static void ask(String name, Body body) {
        if (System.nanoTime() - START > Long.getLong("probe.seconds", 30) * 1_000_000_000L) {
            fact(name, "not run, out of time");
            return;
        }
        fact(name, within(10_000, body));
    }

    /** A group of probes whose setup may fail on some volume. */
    static void section(String name, Section section) {
        try {
            section.run();
        } catch (Exception e) {
            fact("section." + name, "throws " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private static String within(long millis, Body body) {
        String[] result = new String[1];
        Thread work = Thread.ofPlatform().daemon().start(() -> result[0] = outcome(body));
        join(work, millis);
        return work.isAlive() ? "still running after " + millis / 1000 + " s" : result[0];
    }

    /**
     * {@link #outcome} of a call that may wait for the other end of the FIFO at {@code fifo}. A call
     * that waits is given that end, with one byte in it.
     */
    static String releasing(Path fifo, Body body) {
        String[] result = new String[1];
        Thread work = Thread.ofPlatform().daemon().start(() -> result[0] = outcome(body));
        join(work, 1000);
        if (!work.isAlive()) {
            return result[0];
        }
        outcome(() -> {
            // Opening both ways never waits, and frees an opener of either end.
            try (var both = new RandomAccessFile(fifo.toFile(), "rw")) {
                both.write('x');
                Thread.sleep(300);
            }
            return null;
        });
        join(work, 3000);
        return "waited for the other end, then " + (work.isAlive() ? "still waiting" : result[0]);
    }

    private static void join(Thread work, long millis) {
        try {
            work.join(millis);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    static String outcome(Body body) {
        try {
            return String.valueOf(body.run());
        } catch (Throwable e) {
            return "throws " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    /** ASCII with the masks applied. Other characters appear as their code units. */
    static String clean(Object value) {
        String text = String.valueOf(value);
        for (Map.Entry<String, String> mask : MASKS.entrySet()) {
            text = text.replace(mask.getKey(), mask.getValue());
        }
        text = scrub(text, System.getProperty("user.home"), "HOME");
        text = text.replaceAll("/(private/)?var/folders/[^/\\s]+/[^/\\s]+", "/var/folders/XX/YYYY");
        String user = System.getProperty("user.name");
        if (user != null && user.length() > 1) {
            text = text.replaceAll("\\b" + Pattern.quote(user) + "\\b", "USER");
        }
        return ascii(text);
    }

    private static String scrub(String text, String secret, String label) {
        return secret == null || secret.length() < 2 ? text : text.replace(secret, label);
    }

    static String ascii(String text) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                out.append(" | ");
            } else if (c >= 32 && c < 127) {
                out.append(c);
            } else {
                out.append(String.format("<%04x>", (int) c));
            }
        }
        return out.toString();
    }

    static void print() {
        FACTS.forEach((name, value) -> System.out.println(name + " = " + value));
    }

    /** The exit status of a command, or -1 when it could not run. */
    static int run(String... command) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            return process.waitFor(10, TimeUnit.SECONDS) ? process.exitValue() : -1;
        } catch (IOException | InterruptedException e) {
            return -1;
        }
    }

    /** The output of a command on a Mac, its lines joined, or {@code n/a}. */
    static String output(String... command) {
        if (!MAC) {
            return "n/a";
        }
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String text = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            process.waitFor(10, TimeUnit.SECONDS);
            return String.join(" | ", text.strip().lines().toList());
        } catch (IOException | InterruptedException e) {
            return "n/a";
        }
    }

    /** The sorted names in {@code folder}. */
    static List<String> names(Path folder) throws IOException {
        List<String> names = new ArrayList<>();
        try (var stream = Files.newDirectoryStream(folder)) {
            for (Path entry : stream) {
                names.add(entry.getFileName().toString());
            }
        }
        names.sort(null);
        return names;
    }

    /** Removes everything under {@code root}, after unlocking what a probe locked. */
    static void remove(Path root) throws IOException {
        if (MAC) {
            run("/usr/bin/chflags", "-R", "-P", "nouchg,nouappnd", root.toString());
            run("/bin/chmod", "-R", "-P", "-N", root.toString());
        }
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attributes) throws IOException {
                try {
                    Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"));
                } catch (IOException e) {
                    // A volume without permissions refuses this, and the delete below still works.
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                Files.deleteIfExists(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException failure) throws IOException {
                // A volume that keeps attributes in a second file removes it with the first.
                if (failure instanceof NoSuchFileException) {
                    return FileVisitResult.CONTINUE;
                }
                throw failure;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException failure) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
        if (Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("left behind: " + clean(root));
        }
    }
}
