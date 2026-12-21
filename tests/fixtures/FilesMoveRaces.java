import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Moves that something outside the program interrupts. Each mode prints {@code ready} first.
 *
 * <ul>
 *   <li>{@code across <source> <target> [REPLACE_EXISTING]} moves a file and prints {@code moved}
 *       or why the move failed.
 *   <li>{@code swap <folder>} replaces a folder with a file and the file with a folder, until it
 *       is stopped.
 *   <li>{@code swap-hook <folder>} is {@code swap}, with a shutdown hook that says whether the
 *       target exists.
 *   <li>{@code swap-across <folder> <other folder>} moves a file over an existing target on
 *       another file system, until it is stopped.
 * </ul>
 */
public class FilesMoveRaces {
    public static void main(String[] args) throws IOException {
        switch (args[0]) {
            case "across" -> across(Path.of(args[1]), Path.of(args[2]), args.length > 3);
            case "swap" -> swap(Path.of(args[1]));
            case "swap-hook" -> {
                Path target = Path.of(args[1]).resolve("t");
                Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                    System.out.println(Files.exists(target) ? "target present" : "target missing");
                    System.out.flush();
                }));
                swap(Path.of(args[1]));
            }
            case "swap-across" -> swapAcross(Path.of(args[1]), Path.of(args[2]));
            default -> throw new AssertionError(args[0]);
        }
    }

    static void across(Path source, Path target, boolean replace) throws IOException {
        ready();
        try {
            if (replace) {
                Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.move(source, target);
            }
            System.out.println("moved");
        } catch (FileSystemException e) {
            System.out.println("threw " + e.getReason());
            if (e instanceof DirectoryNotEmptyException) {
                for (Throwable suppressed : e.getSuppressed()) {
                    if (suppressed instanceof FileSystemException path) {
                        System.out.println("suppressed-file " + path.getFile());
                        System.out.println("suppressed-other " + path.getOtherFile());
                    }
                }
            }
        }
    }

    static void swap(Path folder) throws IOException {
        Path target = folder.resolve("t");
        Path next = folder.resolve("s");
        Files.createDirectory(target);
        ready();
        while (true) {
            Files.write(next, new byte[] {1});
            Files.move(next, target, StandardCopyOption.REPLACE_EXISTING);
            Files.createDirectory(next);
            Files.move(next, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static void swapAcross(Path folder, Path other) throws IOException {
        Path source = folder.resolve("s");
        Path target = other.resolve("t");
        Files.writeString(target, "old");
        ready();
        while (true) {
            Files.writeString(source, "new");
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static void ready() {
        System.out.println("ready");
        System.out.flush();
    }
}
