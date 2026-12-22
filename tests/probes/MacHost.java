import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.time.ZoneId;

/**
 * The system properties, default locale and zone, temporary folder and file name encoding. {@code
 * java MacHost NAMES_FOLDER ARGUMENT}; the script runs it under several environments. A name that
 * begins {@code locale} or {@code zone} can describe the machine's own settings, and the script
 * hides those values for the run that uses them.
 */
public class MacHost {
    public static void main(String[] args) throws Exception {
        for (String key : new String[] {"os.name", "os.version", "os.arch", "file.separator", "path.separator",
                "java.io.tmpdir", "file.encoding", "native.encoding", "stdout.encoding", "stderr.encoding",
                "stdin.encoding", "sun.jnu.encoding"}) {
            MacProbe.fact("property." + key, System.getProperty(key));
        }
        for (String key : new String[] {"user.language", "user.script", "user.country", "user.variant",
                "user.language.format", "user.script.format", "user.country.format", "user.timezone"}) {
            MacProbe.fact("locale.property " + key, System.getProperty(key));
        }
        MacProbe.fact("property.line.separator", System.lineSeparator().equals("\n") ? "LF" : "other");
        MacProbe.fact("property.user.dir-is-cwd",
                Path.of("").toRealPath().toString().equals(System.getProperty("user.dir")));
        MacProbe.fact("property.user.home-is-HOME", System.getProperty("user.home").equals(System.getenv("HOME")));
        MacProbe.fact("property.user.name-is-USER", System.getProperty("user.name").equals(System.getenv("USER")));
        MacProbe.fact("property.default-charset", Charset.defaultCharset());

        MacProbe.fact("locale.default", Locale.getDefault().toString());
        MacProbe.fact("locale.display", Locale.getDefault(Locale.Category.DISPLAY).toString());
        MacProbe.fact("locale.format", Locale.getDefault(Locale.Category.FORMAT).toString());

        String zone = ZoneId.systemDefault().getId();
        MacProbe.fact("zone.id", zone);
        MacProbe.fact("zone.TimeZone-agrees", TimeZone.getDefault().getID().equals(zone));
        MacProbe.ask("file.localtime-link-up-to-zoneinfo", () -> {
            String link = Files.readSymbolicLink(Path.of("/etc/localtime")).toString();
            int at = link.indexOf("zoneinfo/");
            return at < 0 ? "no zoneinfo/ in it" : link.substring(0, at + 9);
        });
        MacProbe.ask("zone.is-localtime-link-tail", () -> {
            String link = Files.readSymbolicLink(Path.of("/etc/localtime")).toString();
            return link.endsWith("/" + zone);
        });
        MacProbe.ask("file./usr/share/zoneinfo", () -> {
            Path p = Path.of("/usr/share/zoneinfo");
            return Files.isSymbolicLink(p) ? "link to " + Files.readSymbolicLink(p)
                    : Files.isDirectory(p) ? "folder" : "missing";
        });
        MacProbe.fact("file./etc/mime.types", new File("/etc/mime.types").exists());
        MacProbe.fact("file./proc", new File("/proc").exists());

        MacProbe.fact("name.argument", args[1]);
        MacProbe.ask("name.listed", () -> MacProbe.names(Path.of(args[0])));
        MacProbe.ask("name.File.list", () -> Arrays.toString(new File(args[0]).list()));
        MacProbe.ask("name.create-non-ascii", () -> {
            Path folder = Files.createDirectory(Path.of(args[0]).resolveSibling("made-" + ProcessHandle.current().pid()));
            Path made = Files.createFile(folder.resolve("x" + (char) 0xe9 + (char) 0x4e00));
            List<String> names = MacProbe.names(folder);
            Files.delete(made);
            Files.delete(folder);
            return names;
        });
        MacProbe.ask("limit.open-files", () -> {
            List<FileInputStream> open = new ArrayList<>();
            try {
                while (open.size() < 2000) {
                    open.add(new FileInputStream("/dev/null"));
                }
                return "2000 and more";
            } catch (IOException e) {
                return (open.size() / 100 * 100) + "+, then " + e.getMessage();
            } finally {
                for (FileInputStream stream : open) {
                    stream.close();
                }
            }
        });
        MacProbe.fact("limit.processors-positive", Runtime.getRuntime().availableProcessors() > 0);
        MacProbe.print();
    }
}
