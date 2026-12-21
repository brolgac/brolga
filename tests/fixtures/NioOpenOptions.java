import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Every combination of open options on every Files method that opens a file, on a missing file
 * and on one with content: the outcome, then what the file holds afterwards. Runs in a scratch
 * directory.
 */
public class NioOpenOptions {
    static final StandardOpenOption[] CORE = {
        StandardOpenOption.READ, StandardOpenOption.WRITE, StandardOpenOption.APPEND,
        StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.CREATE, StandardOpenOption.CREATE_NEW,
    };
    static final OpenOption[] EXTRA = {
        StandardOpenOption.SYNC, StandardOpenOption.DSYNC, StandardOpenOption.SPARSE,
        StandardOpenOption.DELETE_ON_CLOSE, LinkOption.NOFOLLOW_LINKS,
    };
    static final String[] APIS = { "newOutputStream", "write", "writeString", "newBufferedWriter", "newInputStream" };

    interface Action {
        String run(Path path, OpenOption[] options) throws IOException;
    }

    static String apply(String api, Path path, OpenOption[] options) throws IOException {
        switch (api) {
            case "newOutputStream" -> {
                try (OutputStream out = Files.newOutputStream(path, options)) {
                    out.write("new".getBytes(StandardCharsets.UTF_8));
                }
                return "ok";
            }
            case "write" -> {
                Files.write(path, "new".getBytes(StandardCharsets.UTF_8), options);
                return "ok";
            }
            case "writeString" -> {
                Files.writeString(path, "new", options);
                return "ok";
            }
            case "newBufferedWriter" -> {
                try (BufferedWriter out = Files.newBufferedWriter(path, options)) {
                    out.write("new");
                }
                return "ok";
            }
            default -> {
                try (InputStream in = Files.newInputStream(path, options)) {
                    return "read [" + new String(in.readAllBytes(), StandardCharsets.UTF_8) + "]";
                }
            }
        }
    }

    static String content(Path path) {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            return "missing";
        }
        try {
            return "[" + Files.readString(path) + "]";
        } catch (IOException e) {
            return "unreadable " + e.getClass().getSimpleName();
        }
    }

    static String describe(OpenOption[] options) {
        List<String> names = new ArrayList<>();
        for (OpenOption o : options) {
            names.add(o.toString());
        }
        return names.isEmpty() ? "none" : String.join("+", names);
    }

    public static void main(String[] args) throws IOException {
        List<OpenOption[]> sets = new ArrayList<>();
        for (int mask = 0; mask < 1 << CORE.length; mask++) {
            List<OpenOption> set = new ArrayList<>();
            for (int i = 0; i < CORE.length; i++) {
                if ((mask & 1 << i) != 0) {
                    set.add(CORE[i]);
                }
            }
            sets.add(set.toArray(new OpenOption[0]));
        }
        for (OpenOption extra : EXTRA) {
            sets.add(new OpenOption[] { extra });
            sets.add(new OpenOption[] { StandardOpenOption.WRITE, StandardOpenOption.CREATE, extra });
        }
        int n = 0;
        for (String api : APIS) {
            for (boolean exists : new boolean[] { false, true }) {
                for (OpenOption[] options : sets) {
                    Path path = Path.of("f" + n++);
                    if (exists) {
                        Files.writeString(path, "old content");
                    }
                    String outcome;
                    try {
                        outcome = apply(api, path, options);
                    } catch (Exception e) {
                        outcome = "! " + e;
                    }
                    System.out.println(api + " " + (exists ? "existing" : "missing") + " " + describe(options)
                            + " -> " + outcome + " / " + content(path));
                }
            }
        }
    }
}
