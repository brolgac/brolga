import java.io.*;
import java.nio.file.*;
import static java.nio.file.StandardOpenOption.*;

/**
 * Takes a folder that holds a.txt to e.txt with "old text" in each, a tag for the lines, and the
 * name of the null device.
 */
public class Truncated {
    interface IoAction {
        void run() throws IOException;
    }

    static void attempt(String what, Path p, IoAction action) {
        String result;
        try {
            action.run();
            result = "ok";
        } catch (IOException e) {
            result = e.getClass().getSimpleName();
        }
        String now;
        try {
            now = Files.exists(p) ? "[" + Files.readString(p) + "]" : "absent";
        } catch (IOException e) {
            now = e.getClass().getSimpleName();
        }
        System.out.println(what + ": " + result + ", file now " + now);
    }

    public static void main(String[] args) throws IOException {
        Path dir = Path.of(args[0]);
        String tag = args[1];
        Path a = dir.resolve("a.txt");
        attempt(tag + " writeString", a, () -> Files.writeString(a, "new"));
        Path b = dir.resolve("b.txt");
        attempt(tag + " FileOutputStream", b, () -> {
            try (OutputStream out = new FileOutputStream(b.toFile())) {
                out.write('x');
            }
        });
        Path c = dir.resolve("c.txt");
        attempt(tag + " TRUNCATE_EXISTING", c, () -> {
            try (OutputStream out = Files.newOutputStream(c, WRITE, TRUNCATE_EXISTING)) {
                out.write('y');
            }
        });
        Path d = dir.resolve("d.txt");
        attempt(tag + " CREATE TRUNCATE NOFOLLOW", d, () -> {
            try (OutputStream out = Files.newOutputStream(d, CREATE, TRUNCATE_EXISTING, LinkOption.NOFOLLOW_LINKS)) {
                out.write('z');
            }
        });
        Path e = dir.resolve("e.txt");
        attempt(tag + " APPEND", e, () -> Files.writeString(e, "+more", APPEND));
        Path made = dir.resolve("made.txt");
        attempt(tag + " absent CREATE TRUNCATE", made, () -> Files.writeString(made, "made", CREATE, TRUNCATE_EXISTING));
        attempt(tag + " absent TRUNCATE alone", dir.resolve("none.txt"),
                () -> Files.writeString(dir.resolve("none.txt"), "x", WRITE, TRUNCATE_EXISTING));
        attempt(tag + " folder TRUNCATE", made, () -> Files.newOutputStream(dir, WRITE, TRUNCATE_EXISTING).close());
        try (OutputStream out = new FileOutputStream(args[2])) {
            out.write('n');
            System.out.println(tag + " null device: ok");
        }
    }
}
