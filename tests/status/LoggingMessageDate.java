import java.util.Date;
import java.util.logging.Formatter;
import java.util.logging.Level;
import java.util.logging.LogRecord;

/**
 * A log message with a date or time element: the JVM formats it, and brolgac's
 * Formatter.formatMessage throws UnsupportedOperationException, so that a program that logs does
 * not link date formatting. A plain {0} given a Date still formats.
 */
public class LoggingMessageDate {
    public static void main(String[] args) {
        Formatter formatter = new Formatter() {
            @Override
            public String format(LogRecord record) {
                return formatMessage(record);
            }
        };
        for (String message : new String[] {"at {0}", "on {0,date,yyyy}", "at {0,time,HH}"}) {
            LogRecord record = new LogRecord(Level.INFO, message);
            record.setParameters(new Object[] {new Date(0)});
            try {
                System.out.println(formatter.formatMessage(record));
            } catch (RuntimeException e) {
                System.out.println(e);
            }
        }
    }
}
