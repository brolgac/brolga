import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.SimpleFormatter;

/**
 * A format that asks for the zone's name, given only by a -D option in JAVA_TOOL_OPTIONS: the JVM
 * applies it. A program that never sets the format links no zone names, so brolgac's
 * SimpleFormatter prints the record in its default format and one notice on standard error.
 */
public class LoggingZoneOption {
    public static void main(String[] args) {
        LogRecord record = new LogRecord(Level.INFO, "hello");
        record.setMillis(0);
        try {
            System.out.print(new SimpleFormatter().format(record));
        } catch (RuntimeException e) {
            System.out.println(e);
        }
    }
}
