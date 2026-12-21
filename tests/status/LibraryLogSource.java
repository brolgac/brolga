import java.util.List;
import java.util.logging.Logger;

/** The source of a record that a library method logs. */
public class LibraryLogSource {
    public static void main(String[] args) {
        System.setErr(System.out);
        System.setProperty("java.util.logging.SimpleFormatter.format", "%2$s: %5$s%n");
        List.of("hello").forEach(Logger.getLogger("probe")::info);
    }
}
