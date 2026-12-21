package ftd;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ServiceConfigurationError;

/** Probes content types through the detectors the class path lists. */
public class Main {
    public static void main(String[] args) {
        System.out.println("start");
        for (String name : new String[] {"x.zzz", "x.txt", "x.html", "x.unknownext", "/", "a.io", "x.zzz"}) {
            probe(Path.of(name));
        }
        probe(null);
    }

    private static void probe(Path path) {
        try {
            System.out.println(path + " is " + Files.probeContentType(path));
        } catch (IOException | ServiceConfigurationError e) {
            System.out.println(path + " threw " + e);
        } catch (NullPointerException | NoClassDefFoundError e) {
            System.out.println(path + " threw " + e.getClass().getName());
        }
    }
}
