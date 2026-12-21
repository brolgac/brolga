import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/**
 * A format set with the property's name as a literal key and a value computed by a branch: a
 * ternary and a switch. javac pushes the key before it branches, so the key reaches
 * {@code System.setProperty} through the merge of the branches, and it is still that constant on
 * every path. Records have fixed times.
 */
public class LoggingBranchedFormat {
    private static void print(String label) {
        LogRecord record = new LogRecord(Level.INFO, label);
        record.setMillis(1700000000123L);
        record.setLoggerName("branched");
        record.setSourceClassName("Source");
        System.out.print(new SimpleFormatter().format(record));
    }

    public static void main(String[] args) {
        String configured = args.length > 0 ? args[0] : null;
        System.setProperty("java.util.logging.SimpleFormatter.format",
                configured != null ? configured : "[%1$tc] %4$s: %5$s%n");
        print("ternary");

        int style = args.length + 2;
        System.setProperty("java.util.logging.SimpleFormatter.format", switch (style) {
            case 0 -> "%1$tT %5$s%n";
            case 1 -> "%1$s %5$s%n";
            default -> "[%1$tZ] %1$s %5$s%n";
        });
        print("switch");

        Logger logger = Logger.getLogger("branched");
        logger.setFilter(record -> {
            record.setMillis(1720000000999L);
            record.setSourceClassName("Source");
            record.setSourceMethodName("main");
            return true;
        });
        logger.info("logger");
    }
}
