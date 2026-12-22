import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Shared by the probes for issue 526. A fact is one line, {@code key = value}, written when it is
 * known. A line that starts with {@code #} is detail for the private log. MacReport alone decides
 * what may be posted.
 */
final class MacProbe {
    static final boolean MAC = System.getProperty("os.name").startsWith("Mac");

    private static final long START = System.nanoTime();

    /** The texts the C library gives for the errors a probe can meet, on macOS and on Linux. */
    private static final String[][] ERRORS = {
        {"Operation not permitted", "EPERM"},
        {"No such file or directory", "ENOENT"},
        {"Input/output error", "EIO"},
        {"Device not configured", "ENXIO"},
        {"No such device or address", "ENXIO"},
        {"Bad file descriptor", "EBADF"},
        {"Permission denied", "EACCES"},
        {"Resource busy", "EBUSY"},
        {"Device or resource busy", "EBUSY"},
        {"File exists", "EEXIST"},
        {"Cross-device link", "EXDEV"},
        {"Invalid cross-device link", "EXDEV"},
        {"Not a directory", "ENOTDIR"},
        {"Is a directory", "EISDIR"},
        {"Invalid argument", "EINVAL"},
        {"Too many open files in system", "ENFILE"},
        {"Too many open files", "EMFILE"},
        {"No space left on device", "ENOSPC"},
        {"Read-only file system", "EROFS"},
        {"Too many links", "EMLINK"},
        {"File name too long", "ENAMETOOLONG"},
        {"Directory not empty", "ENOTEMPTY"},
        {"Too many levels of symbolic links", "ELOOP"},
        {"Illegal byte sequence", "EILSEQ"},
        {"Invalid or incomplete multibyte or wide character", "EILSEQ"},
        {"Operation not supported on socket", "EOPNOTSUPP"},
        {"Operation not supported on transport endpoint", "EOPNOTSUPP"},
        {"Operation not supported", "ENOTSUP"},
        {"Function not implemented", "ENOSYS"},
        {"Inappropriate ioctl for device", "ENOTTY"},
    };

    private MacProbe() {
    }

    // ---- output ----------------------------------------------------------------

    static synchronized void fact(String key, Object value) {
        System.out.println(key + " = " + printable(String.valueOf(value)));
        System.out.flush();
    }

    static synchronized void detail(Object text) {
        System.out.println("# " + printable(String.valueOf(text)));
        System.out.flush();
    }

    /** One line of ASCII. Other characters appear as their code units. */
    private static String printable(String text) {
        StringBuilder out = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (c >= 32 && c < 127) {
                out.append(c);
            } else {
                out.append(String.format("<%04x>", (int) c));
            }
        }
        return out.toString();
    }

    static String yes(boolean value) {
        return value ? "yes" : "no";
    }

    /** The code units of one name, such as {@code 0063 0061}. */
    static String units(String name) {
        return String.join(" ", name.chars().mapToObj(c -> String.format("%04x", c)).toList());
    }

    static String units(List<String> names) {
        return names.isEmpty() ? "none" : names.size() > 1 ? "several" : units(names.getFirst());
    }

    // ---- folders ---------------------------------------------------------------

    /**
     * A folder the script handed over. It is a plain, resolved path inside the work folder, or the
     * script's own folder in /dev/shm.
     */
    static Path folder(String argument) throws IOException {
        Path path = Path.of(argument);
        Path work = Path.of("").toAbsolutePath();
        boolean ours = path.startsWith(work) || argument.startsWith("/dev/shm/brolga526.");
        if (!argument.matches("/[A-Za-z0-9/._+-]*") || !ours || !Files.isDirectory(path)
                || !path.toRealPath().equals(path)) {
            throw new IllegalArgumentException("not a folder of this run: " + argument);
        }
        return path;
    }

    // ---- probes ----------------------------------------------------------------

    /**
     * One probe's facts. An exception before {@link #ready} is a failed setup. Nothing is written
     * once the probe is closed.
     */
    static final class Probe {
        private final String name;
        private boolean ready;
        private boolean closed;

        private Probe(String name) {
            this.name = name;
        }

        synchronized void ready() {
            ready = true;
        }

        synchronized void fact(String field, Object value) {
            if (!closed) {
                MacProbe.fact(field.isEmpty() ? name : name + "." + field, value);
            }
        }

        private synchronized void failed(Throwable e) {
            if (e instanceof Unsupported) {
                fact("setup", "unsupported");
                return;
            }
            fact(ready ? "probe" : "setup", "failed");
            detail(name + ": " + e);
        }

        private synchronized void abandon() {
            fact("probe", "unfinished");
            closed = true;
        }
    }

    /** The system has no such thing, so there is nothing to probe. */
    static final class Unsupported extends RuntimeException {
        private static final long serialVersionUID = 1;
    }

    interface Body {
        void run(Probe probe) throws Exception;
    }

    interface Call {
        Object run() throws Throwable;
    }

    static void probe(String name, Body body) {
        Probe probe = new Probe(name);
        if (System.nanoTime() - START > Long.getLong("probe.seconds", 60) * 1_000_000_000L) {
            probe.fact("probe", "not run");
            return;
        }
        Thread work = Thread.ofPlatform().daemon().start(() -> {
            try {
                body.run(probe);
            } catch (Throwable e) {
                probe.failed(e);
            }
        });
        join(work, 15_000);
        if (work.isAlive()) {
            probe.abandon();
        }
    }

    static void require(boolean condition, String what) {
        if (!condition) {
            throw new IllegalStateException("setup: " + what);
        }
    }

    static void requireMac() {
        if (!MAC) {
            throw new Unsupported();
        }
    }

    /** {@code ok}, {@code returned true} or {@code false}, or what was thrown. */
    static String outcome(Call call) {
        try {
            Object value = call.run();
            return value instanceof Boolean answer ? "returned " + answer : "ok";
        } catch (Throwable e) {
            return thrown(e);
        }
    }

    /** The exception's class and, where its text names one, the error. The text stays private. */
    static String thrown(Throwable e) {
        detail(e);
        String errno = errno(e);
        return "throws " + e.getClass().getSimpleName() + (errno.isEmpty() ? "" : " " + errno);
    }

    static String errno(Throwable e) {
        String reason = e instanceof FileSystemException system ? system.getReason() : e.getMessage();
        if (reason == null) {
            return "";
        }
        if (e instanceof FileNotFoundException) {
            reason = reason.substring(reason.lastIndexOf('(') + 1);
        }
        for (String[] error : ERRORS) {
            if (reason.startsWith(error[0])) {
                return error[1];
            }
        }
        return "";
    }

    /**
     * {@link #outcome} of a call that may wait for the other end of a FIFO. After a second, each of
     * {@code ends} that is a FIFO at that moment is opened and closed. A call that still waits is
     * {@code unfinished}, and its files are then in no state to be looked at.
     */
    static String releasing(Probe probe, Call call, Path... ends) {
        String[] result = new String[1];
        Thread work = Thread.ofPlatform().daemon().start(() -> result[0] = outcome(call));
        join(work, 1000);
        if (work.isAlive()) {
            for (Path end : ends) {
                if (isFifo(end)) {
                    probe.fact("waited-for-fifo", "yes");
                    openBothWays(end);
                }
            }
            join(work, 5000);
        }
        return work.isAlive() ? "unfinished" : result[0];
    }

    static boolean isFifo(Path path) {
        try {
            int mode = (Integer) Files.getAttribute(path, "unix:mode", LinkOption.NOFOLLOW_LINKS);
            return (mode & 0170000) == 0010000;
        } catch (IOException e) {
            return false;
        }
    }

    /** Never waits, and frees an opener of either end. Nothing is written. */
    private static void openBothWays(Path fifo) {
        try (var _ = new RandomAccessFile(fifo.toFile(), "rw")) {
            Thread.sleep(300);
        } catch (IOException | InterruptedException e) {
            detail(e);
        }
    }

    private static void join(Thread work, long millis) {
        try {
            work.join(millis);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    // ---- commands --------------------------------------------------------------

    /** A command's exit status, or -1 when it did not finish, and what it printed. */
    record Ran(int status, String output) {
    }

    static Ran run(String... command) throws IOException, InterruptedException {
        Path output = Files.createTempFile(Path.of("").toAbsolutePath(), "command", ".out");
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true)
                    .redirectOutput(output.toFile()).start();
            int status = -1;
            if (process.waitFor(10, TimeUnit.SECONDS)) {
                status = process.exitValue();
            } else {
                process.destroyForcibly();
            }
            String text = Files.readString(output, StandardCharsets.ISO_8859_1);
            if (status != 0) {
                detail(String.join(" ", command) + " -> " + status + ": " + text.strip());
            }
            return new Ran(status, text);
        } finally {
            Files.delete(output);
        }
    }

    static void must(String... command) throws IOException, InterruptedException {
        require(run(command).status() == 0, command[0]);
    }

    /** The BSD file flags, such as {@code hidden,nodump}, or {@code -}. */
    static String flags(Path path) throws IOException, InterruptedException {
        Ran ran = run("/usr/bin/stat", "-f", "%Sf", path.toString());
        return ran.status() == 0 ? ran.output().strip() : "unreadable";
    }

    static void setFlag(String flag, Path path) throws IOException, InterruptedException {
        requireMac();
        must("/usr/bin/chflags", flag, path.toString());
        require(List.of(flags(path).split(",")).contains(flag), "flag " + flag);
    }

    /** The entries {@code ls} prints under a file, without the line that names it. */
    static List<String> acl(Path path) throws IOException, InterruptedException {
        Ran ran = run("/bin/ls", "-lde", path.toString());
        require(ran.status() == 0, "ls");
        return ran.output().lines().filter(line -> line.matches(" \\d+: .*")).map(String::strip).toList();
    }

    // ---- files -----------------------------------------------------------------

    static String mode(Path path, LinkOption... options) throws IOException {
        return PosixFilePermissions.toString(Files.getPosixFilePermissions(path, options));
    }

    static void chmod(Path path, String mode) throws IOException {
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(mode));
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

    /**
     * Creates {@code name} in {@code folder} with its UTF-8 bytes as they are. A shell does it,
     * because the JVM may change the composition of a name on its way to the system.
     */
    static void createExactly(Path folder, String name) throws IOException, InterruptedException {
        StringBuilder escapes = new StringBuilder();
        for (byte b : name.getBytes(StandardCharsets.UTF_8)) {
            escapes.append(String.format("\\%03o", b & 0xff));
        }
        must("/bin/sh", "-c", ": > \"$1/$(printf '" + escapes + "')\"", "sh", folder.toString());
    }

    /**
     * How {@code time} relates to the time that was set, the one before, and the modified time.
     * Any of the three may be null.
     */
    static String time(FileTime time, FileTime set, FileTime before, FileTime modified) {
        if (set != null && time.equals(set)) {
            return "as-set";
        }
        if (set != null && Math.abs(time.to(TimeUnit.MILLISECONDS) - set.to(TimeUnit.MILLISECONDS)) < 2000) {
            return "as-set-rounded";
        }
        if (before != null && time.equals(before)) {
            return "unchanged";
        }
        if (modified != null && time.equals(modified)) {
            return "as-modified";
        }
        return "other";
    }
}
