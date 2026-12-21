import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/**
 * Logging that never needs the zone's name or the time as an object: the default format, and a
 * constant format of {@code %t} conversions and other arguments. Such a program links no
 * {@code java.time} class and no zone names, and neither does setting a property whose key the
 * compiler cannot read, or {@code System.setProperties}. Records have fixed times.
 */
public class LoggingNoZone {
    public static void main(String[] args) {
        Logger logger = Logger.getLogger("plain");
        logger.setFilter(record -> {
            record.setMillis(1720000000999L);
            record.setSourceClassName("Source");
            record.setSourceMethodName("method");
            return true;
        });
        logger.info("default format");

        LogRecord record = new LogRecord(Level.WARNING, "a record");
        record.setMillis(1700000000123L);
        record.setSourceClassName("Source");
        System.out.print(new SimpleFormatter().format(record));
        System.out.println(record.getMillis());
        for (long millis : new long[] {Long.MIN_VALUE, Long.MIN_VALUE + 1, Long.MIN_VALUE + 807,
                Long.MIN_VALUE + 808, -1L, -999L, -1000L, -1001L, Long.MAX_VALUE}) {
            LogRecord extreme = new LogRecord(Level.FINE, "extreme");
            extreme.setMillis(millis);
            System.out.println(millis + " -> " + extreme.getMillis());
        }

        String mode = args.length > 0 ? args[0] : "plain";
        System.setProperty("app.mode", mode);
        System.setProperty("app." + mode, "on");
        Properties properties = new Properties();
        properties.putAll(System.getProperties());
        properties.setProperty("app.copied", "yes");
        System.setProperties(properties);
        System.out.println(System.getProperty("app.plain") + " " + System.getProperty("app.copied"));
        System.setProperty("java.util.logging.SimpleFormatter.format", "[%1$tF %1$tT.%1$tL %1$tz] [%4$-7s] %3$s: %5$s%n");
        System.out.print(new SimpleFormatter().format(record));
        logger.warning("constant format");
    }
}
