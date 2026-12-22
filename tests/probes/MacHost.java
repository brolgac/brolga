import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The system properties, default locale and zone, temporary folder and file name encoding. {@code
 * java MacHost MODE NAMES_FOLDER ARGUMENT}, from the work folder. The script runs mode {@code host}
 * once as it finds the environment, and each other mode under a setting of its own.
 */
public class MacHost {
    public static void main(String[] args) throws Exception {
        switch (args[0]) {
            case "host" -> host();
            case "locale" -> {
                locale();
                encodings();
                names(Path.of(args[1]), args[2]);
            }
            case "zone" -> zone();
            case "tmpdir" -> temporary();
            default -> throw new IllegalArgumentException(args[0]);
        }
    }

    private static void host() {
        MacProbe.fact("property.os.version", System.getProperty("os.version"));
        temporary();
        Path types = Path.of("/etc/mime.types");
        MacProbe.fact("file.mime.types-exists",
                Files.exists(types) ? "yes" : Files.notExists(types) ? "no" : "unknown");
        MacProbe.probe("file.localtime", probe -> {
            probe.ready();
            probe.fact("", linkOr(Path.of("/etc/localtime")));
        });
        MacProbe.probe("file.zoneinfo", probe -> {
            probe.ready();
            probe.fact("", linkOr(Path.of("/usr/share/zoneinfo")));
        });
        MacProbe.probe("limit.open-files", probe -> {
            probe.ready();
            List<FileInputStream> open = new ArrayList<>();
            try {
                while (open.size() < 12000) {
                    open.add(new FileInputStream("/dev/null"));
                }
                probe.fact("", "12000 or more");
            } catch (IOException e) {
                MacProbe.detail(e);
                probe.fact("", open.size());
            } finally {
                for (FileInputStream stream : open) {
                    stream.close();
                }
            }
        });
    }

    /** Where a link leads, or what else is there. A failed lookup throws. */
    private static String linkOr(Path path) throws IOException {
        if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
            return "missing";
        }
        BasicFileAttributes found = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        return found.isSymbolicLink() ? "link to " + Files.readSymbolicLink(path)
                : found.isDirectory() ? "folder" : "not a link";
    }

    private static void temporary() {
        MacProbe.fact("temporary.java.io.tmpdir", System.getProperty("java.io.tmpdir"));
        MacProbe.fact("temporary.TMPDIR", System.getenv("TMPDIR"));
    }

    private static void locale() {
        for (String key : new String[] {"language", "script", "country", "variant"}) {
            MacProbe.fact("locale.user." + key, System.getProperty("user." + key));
            MacProbe.fact("locale.user." + key + ".format", System.getProperty("user." + key + ".format"));
        }
        MacProbe.fact("locale.default", Locale.getDefault());
        MacProbe.fact("locale.display", Locale.getDefault(Locale.Category.DISPLAY));
        MacProbe.fact("locale.format", Locale.getDefault(Locale.Category.FORMAT));
    }

    private static void encodings() {
        for (String key : new String[] {"file.encoding", "native.encoding", "stdout.encoding", "stderr.encoding",
                "stdin.encoding", "sun.jnu.encoding"}) {
            MacProbe.fact("encoding." + key, System.getProperty(key));
        }
        MacProbe.fact("encoding.default-charset", Charset.defaultCharset());
    }

    private static void names(Path folder, String argument) {
        MacProbe.fact("name.argument", MacProbe.units(List.of(argument)));
        MacProbe.probe("name.listed", probe -> {
            probe.ready();
            probe.fact("stream", MacProbe.units(MacProbe.names(folder)));
            probe.fact("File.list", MacProbe.units(Arrays.asList(folder.toFile().list())));
        });
        MacProbe.probe("name.created", probe -> {
            Path made = Files.createTempDirectory(folder.getParent(), "made");
            probe.ready();
            probe.fact("result", MacProbe.outcome(
                    () -> Files.createFile(made.resolve("x" + (char) 0xe9 + (char) 0x4e00))));
            probe.fact("listed", MacProbe.units(MacProbe.names(made)));
        });
    }

    private static void zone() {
        MacProbe.fact("zone.TZ", System.getenv("TZ"));
        MacProbe.fact("zone.id", ZoneId.systemDefault().getId());
        MacProbe.fact("zone.TimeZone", TimeZone.getDefault().getID());
    }
}
