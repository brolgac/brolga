import java.io.File;
import java.io.FileFilter;
import java.io.FileWriter;
import java.io.FilenameFilter;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.List;

/**
 * File operations that must not change a file the JVM leaves alone: DELETE_ON_CLOSE on a
 * symbolic link and on a replaced name, arguments that fail validation before the file is
 * opened, the order in which open options are rejected, and null directory filters. Runs in a
 * scratch directory holding `file` ("keep") and `link`, a symbolic link to it.
 */
public class NioFileSafety {
    interface Action {
        Object run() throws Exception;
    }

    static void check(String label, Action action) {
        String cwd = System.getProperty("user.dir");
        try {
            System.out.println(label + " -> " + String.valueOf(action.run()).replace(cwd, "<cwd>"));
        } catch (NullPointerException e) {
            // The JVM's helpful messages describe its own bytecode, so only the class is compared.
            System.out.println(label + " !! " + e.getClass().getName());
        } catch (Exception e) {
            String message = String.valueOf(e.getMessage()).replace(cwd, "<cwd>");
            System.out.println(label + " !! " + e.getClass().getName() + ": " + message);
        }
    }

    /** Runs the action on a file holding "keep", then prints what the file holds. */
    static void checkKeeps(String label, Action action) throws Exception {
        Path file = Path.of("file");
        Files.writeString(file, "keep");
        check(label, action);
        System.out.println("  file holds \"" + Files.readString(file) + "\"");
    }

    public static void main(String[] args) throws Exception {
        Path file = Path.of("file");
        Path link = Path.of("link");
        Path absent = Path.of("absent");

        check("doc link read", () -> {
            try (InputStream in = Files.newInputStream(link, StandardOpenOption.DELETE_ON_CLOSE)) {
                return in.read();
            }
        });
        check("doc link truncate", () -> {
            try (OutputStream out = Files.newOutputStream(link, StandardOpenOption.DELETE_ON_CLOSE,
                    StandardOpenOption.TRUNCATE_EXISTING)) {
                return "opened";
            }
        });
        check("after doc link", () -> Files.readString(file) + " " + Files.exists(link, LinkOption.NOFOLLOW_LINKS));

        check("doc read", () -> {
            InputStream in = Files.newInputStream(file, StandardOpenOption.DELETE_ON_CLOSE);
            boolean existsWhileOpen = Files.exists(file);
            int first = in.read();
            Files.writeString(file, "replacement");
            in.close();
            in.close();
            return existsWhileOpen + " " + first + " " + Files.readString(file);
        });
        check("doc create new", () -> {
            Path fresh = Path.of("fresh");
            try (OutputStream out = Files.newOutputStream(fresh, StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.DELETE_ON_CLOSE)) {
                out.write(1);
                return Files.exists(fresh);
            }
        });
        check("doc create new existing", () -> {
            try (OutputStream out = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.DELETE_ON_CLOSE)) {
                return "opened";
            }
        });
        check("after failed doc", () -> Files.readString(file));
        check("doc directory", () -> {
            try (InputStream in = Files.newInputStream(Path.of("."), StandardOpenOption.DELETE_ON_CLOSE)) {
                return in.read();
            }
        });
        check("directory survives", () -> Files.isDirectory(Path.of(".")));

        check("null bytes", () -> Files.write(file, (byte[]) null));
        check("null lines", () -> Files.write(file, (Iterable<String>) null));
        check("null lines charset", () -> Files.write(file, List.of("x"), (Charset) null));
        check("null string", () -> Files.writeString(file, null));
        check("null string charset", () -> Files.writeString(file, "x", (Charset) null));
        check("null writer charset", () -> Files.newBufferedWriter(file, (Charset) null));
        check("null reader charset", () -> Files.newBufferedReader(file, null));
        check("null readString charset", () -> Files.readString(file, null));
        check("null readAllLines charset", () -> Files.readAllLines(file, null));
        check("after nulls", () -> Files.readString(file));
        checkKeeps("null option array", () -> Files.write(file, new byte[0], (OpenOption[]) null));
        checkKeeps("null option", () -> Files.newOutputStream(file, (OpenOption) null));
        checkKeeps("read option on write", () -> Files.writeString(file, "x", StandardOpenOption.READ));
        checkKeeps("output null then read", () -> Files.newOutputStream(file, null, StandardOpenOption.READ));
        checkKeeps("output read then null", () -> Files.newOutputStream(file, StandardOpenOption.READ, null));
        checkKeeps("writeString inconsistent sequence", () -> Files.writeString(file, new CharSequence() {
            public int length() {
                return 1;
            }

            public char charAt(int i) {
                return 'x';
            }

            public CharSequence subSequence(int start, int end) {
                return "x".subSequence(start, end);
            }

            @Override
            public String toString() {
                throw new UnsupportedOperationException("toString");
            }
        }));
        checkKeeps("null FileWriter charset", () -> new FileWriter("file", (Charset) null));
        checkKeeps("null FileWriter append charset", () -> new FileWriter("file", (Charset) null, true));
        check("absent null bytes", () -> Files.write(absent, (byte[]) null));
        check("absent null writer charset", () -> Files.newBufferedWriter(absent, (Charset) null));
        check("absent exists", () -> Files.exists(absent));

        OpenOption[][] optionSets = {
            {StandardOpenOption.APPEND, StandardOpenOption.WRITE},
            {StandardOpenOption.WRITE, StandardOpenOption.APPEND},
            {StandardOpenOption.APPEND, null},
            {StandardOpenOption.READ, null},
            {null, StandardOpenOption.APPEND},
        };
        for (OpenOption[] options : optionSets) {
            check("input " + Arrays.toString(options), () -> {
                try (InputStream in = Files.newInputStream(file, options)) {
                    return "opened";
                }
            });
        }
        check("nofollow input", () -> {
            try (InputStream in = Files.newInputStream(link, LinkOption.NOFOLLOW_LINKS)) {
                return "opened";
            }
        });
        check("nofollow output truncate", () -> {
            try (OutputStream out = Files.newOutputStream(link, LinkOption.NOFOLLOW_LINKS,
                    StandardOpenOption.TRUNCATE_EXISTING)) {
                return "opened";
            }
        });
        check("after nofollow", () -> Files.readString(file));

        File dir = new File("listed");
        dir.mkdir();
        new File(dir, "a").createNewFile();
        new File(dir, "b").createNewFile();
        check("list null filter", () -> {
            String[] names = dir.list((FilenameFilter) null);
            Arrays.sort(names);
            return Arrays.toString(names);
        });
        check("listFiles null name filter", () -> dir.listFiles((FilenameFilter) null).length);
        check("listFiles null file filter", () -> dir.listFiles((FileFilter) null).length);
    }
}
