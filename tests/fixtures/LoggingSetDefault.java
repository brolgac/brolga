import java.util.TimeZone;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/**
 * The default format before and after {@link TimeZone#setDefault}, in a program that never sets
 * the format: the time follows the new zone, through a formatter made before the call and one
 * made after it, and through a logger. Records have fixed times.
 */
public class LoggingSetDefault {
    private static LogRecord record(long time) {
        LogRecord record = new LogRecord(Level.INFO, "at " + time);
        record.setMillis(time);
        record.setLoggerName("zones");
        record.setSourceClassName("Source");
        return record;
    }

    public static void main(String[] args) {
        Logger logger = Logger.getLogger("zones");
        logger.setFilter(r -> {
            r.setMillis(1700000000123L);
            r.setSourceClassName("Source");
            r.setSourceMethodName("main");
            return true;
        });
        SimpleFormatter before = new SimpleFormatter();
        System.out.print(before.format(record(1720000000999L)));
        logger.info("before setDefault");

        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"));
        System.out.print(before.format(record(1720000000999L)));
        System.out.print(new SimpleFormatter().format(record(1700000000123L)));
        logger.info("after setDefault");

        TimeZone.setDefault(TimeZone.getTimeZone("America/Sao_Paulo"));
        System.out.print(before.format(record(0L)));
        TimeZone.setDefault(null);
        System.out.print(before.format(record(0L)));
        logger.info("after setDefault(null)");
    }
}
