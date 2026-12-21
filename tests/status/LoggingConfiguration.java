import java.util.logging.LogManager;

/** Logging configuration through {@code LogManager} and {@code logging.properties}. */
public class LoggingConfiguration {
    public static void main(String[] args) {
        LogManager.getLogManager().reset();
    }
}
