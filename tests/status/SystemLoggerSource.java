import java.util.stream.Stream;

/** The source of a record that a library method logs through System.Logger. */
public class SystemLoggerSource {
    public static void main(String[] args) {
        System.setErr(System.out);
        System.setProperty("java.util.logging.SimpleFormatter.format", "%2$s: %5$s%n");
        System.Logger logger = System.getLogger("probe");
        Stream.of("hello").<System.Logger.Level>collect(() -> System.Logger.Level.INFO, logger::log, (a, b) -> { });
    }
}
