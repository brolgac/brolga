import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The system properties, default locale and zone, temporary folder and file name encoding. {@code
 * java MacHost NAMES_FOLDER ARGUMENT MODE}, from the work folder.
 *
 * <p>The script runs it once as the user has it, mode {@code host}, which states nothing that
 * depends on the user's locale or zone. Every other mode runs under a setting the script chose.
 * {@code -Dexpect.language}, {@code -Dexpect.country} and {@code -Dexpect.zone} say what that run
 * asked for, and the answer is only whether it was given. Keys that begin {@code private.} are for
 * the report's comparisons and are never posted.
 */
public class MacHost {
    public static void main(String[] args) throws Exception {
        Path names = MacProbe.folder(args[0]);
        switch (args[2]) {
            case "host" -> host();
            case "forced" -> {
                locale();
                encodings();
                names(names, args[1]);
            }
            case "no-locale" -> {
                system();
                encodings();
                names(names, args[1]);
            }
            case "zone" -> zone();
            case "zone-unset" -> localtime();
            case "tmpdir" -> temporary();
            default -> throw new IllegalArgumentException(args[2]);
        }
    }

    private static void host() {
        MacProbe.fact("property.os.name", System.getProperty("os.name"));
        MacProbe.fact("property.os.version", System.getProperty("os.version"));
        MacProbe.fact("property.os.arch", System.getProperty("os.arch"));
        MacProbe.fact("property.file.separator-is-slash", MacProbe.yes(File.separator.equals("/")));
        MacProbe.fact("property.path.separator-is-colon", MacProbe.yes(File.pathSeparator.equals(":")));
        MacProbe.fact("property.line.separator-is-LF", MacProbe.yes(System.lineSeparator().equals("\n")));
        MacProbe.probe("property.user.dir-is-cwd", probe -> {
            probe.ready();
            probe.fact("", MacProbe.yes(Path.of("").toRealPath().toString().equals(System.getProperty("user.dir"))));
        });
        temporary();
        MacProbe.fact("file.mime.types-exists", MacProbe.yes(new File("/etc/mime.types").exists()));
        MacProbe.fact("file.proc-exists", MacProbe.yes(new File("/proc").exists()));
        MacProbe.probe("file.localtime", probe -> {
            Path localtime = Path.of("/etc/localtime");
            boolean link = Files.isSymbolicLink(localtime);
            probe.ready();
            probe.fact("is-link", MacProbe.yes(link));
            if (link) {
                String to = Files.readSymbolicLink(localtime).toString();
                int at = to.indexOf("zoneinfo/");
                probe.fact("names-zoneinfo", MacProbe.yes(at >= 0));
                if (at >= 0) {
                    probe.fact("up-to-zoneinfo", to.substring(0, at + 9));
                }
            }
        });
        MacProbe.probe("file.zoneinfo", probe -> {
            Path zoneinfo = Path.of("/usr/share/zoneinfo");
            probe.ready();
            if (Files.isSymbolicLink(zoneinfo)) {
                probe.fact("", "link");
                probe.fact("link-to", Files.readSymbolicLink(zoneinfo));
            } else {
                probe.fact("", Files.isDirectory(zoneinfo, LinkOption.NOFOLLOW_LINKS) ? "folder" : "missing");
            }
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

    private static void temporary() {
        String folder = System.getProperty("java.io.tmpdir");
        String variable = System.getenv("TMPDIR");
        MacProbe.fact("private.java.io.tmpdir", folder);
        MacProbe.fact("temporary.java.io.tmpdir-ends-with-slash", MacProbe.yes(folder.endsWith("/")));
        MacProbe.fact("temporary.java.io.tmpdir-under-var-folders",
                MacProbe.yes(folder.matches("(/private)?/var/folders/.*")));
        MacProbe.fact("temporary.java.io.tmpdir-is-TMPDIR",
                MacProbe.yes(variable != null && Path.of(folder).equals(Path.of(variable))));
    }

    private static void locale() {
        String language = System.getProperty("expect.language");
        if (language == null) {
            return;
        }
        String country = System.getProperty("expect.country");
        Locale asked = Locale.of(language, country);
        MacProbe.fact("locale.default-is-asked", MacProbe.yes(Locale.getDefault().equals(asked)));
        MacProbe.fact("locale.display-is-asked",
                MacProbe.yes(Locale.getDefault(Locale.Category.DISPLAY).equals(asked)));
        MacProbe.fact("locale.format-is-asked",
                MacProbe.yes(Locale.getDefault(Locale.Category.FORMAT).equals(asked)));
        MacProbe.fact("locale.user.language-is-asked",
                MacProbe.yes(language.equals(System.getProperty("user.language"))));
        MacProbe.fact("locale.user.country-is-asked",
                MacProbe.yes(country.equals(System.getProperty("user.country"))));
    }

    /** With no locale variables the JVM takes the system's settings, which only the report reads. */
    private static void system() {
        for (String key : new String[] {"language", "script", "country"}) {
            MacProbe.fact("private.user." + key, System.getProperty("user." + key, ""));
            MacProbe.fact("private.user." + key + ".format", System.getProperty("user." + key + ".format", ""));
        }
        shape("default", Locale.getDefault());
        shape("display", Locale.getDefault(Locale.Category.DISPLAY));
        shape("format", Locale.getDefault(Locale.Category.FORMAT));
    }

    private static void shape(String name, Locale locale) {
        String shape = locale.toString().replaceAll("[a-z]", "l").replaceAll("[A-Z]", "U").replaceAll("[0-9]", "9");
        MacProbe.fact("locale." + name + ".shape", shape.isEmpty() ? "empty" : shape);
    }

    private static void encodings() {
        for (String key : new String[] {"file.encoding", "native.encoding", "stdout.encoding", "stderr.encoding",
                "stdin.encoding", "sun.jnu.encoding"}) {
            MacProbe.fact("encoding." + key, System.getProperty(key));
        }
        MacProbe.fact("encoding.default-charset", Charset.defaultCharset());
    }

    private static void names(Path folder, String argument) {
        MacProbe.fact("name.argument", MacProbe.units(argument));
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
        String zone = ZoneId.systemDefault().getId();
        String asked = System.getProperty("expect.zone");
        if (asked != null) {
            MacProbe.fact("zone.id-is-asked", MacProbe.yes(zone.equals(asked)));
        }
        MacProbe.fact("zone.id-is-GMT", MacProbe.yes(zone.equals("GMT")));
        MacProbe.fact("zone.id-is-GMT-or-UTC",
                MacProbe.yes(List.of("GMT", "UTC", "Etc/UTC", "Etc/GMT", "Z").contains(zone)));
        MacProbe.fact("zone.TimeZone-agrees", MacProbe.yes(TimeZone.getDefault().getID().equals(zone)));
    }

    private static void localtime() {
        MacProbe.probe("zone.is-localtime-link-tail", probe -> {
            String link = Files.readSymbolicLink(Path.of("/etc/localtime")).toString();
            probe.ready();
            probe.fact("", MacProbe.yes(link.endsWith("/" + ZoneId.systemDefault().getId())));
        });
    }
}
