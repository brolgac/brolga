import java.util.logging.Formatter;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

// Log messages with parameters, substituted by Formatter.formatMessage through MessageFormat with
// the message read at run time. The program makes no Date, so it links no date formatting.
public class MessageLogging {
    static final class Printing extends Handler {
        @Override
        public void publish(LogRecord record) {
            System.out.println(record.getLevel() + " " + getFormatter().formatMessage(record));
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    }

    public static void main(String[] args) {
        Logger logger = Logger.getLogger("messages");
        logger.setUseParentHandlers(false);
        Handler handler = new Printing();
        handler.setFormatter(new Formatter() {
            @Override
            public String format(LogRecord record) {
                return formatMessage(record);
            }
        });
        logger.addHandler(handler);
        int n = args.length + 3;
        logger.info("hello " + n);
        logger.log(Level.INFO, "hello {0}", n);
        logger.log(Level.WARNING, "{0} of {1,number,#.##} and {1,number,percent}", new Object[] {"part", 0.125});
        logger.log(Level.INFO, "{0,choice,0#none|1#one|1<{0,number,integer} items}", 7);
        logger.log(Level.INFO, "'{0}' is quoted, {0} is not, {1} is missing", "x");
        logger.log(Level.INFO, "a bad pattern {x} is left as written", 1);
        logger.log(Level.INFO, "no parameters {0}");
        logger.log(Level.INFO, "{0} and {1}", new Object[] {null, 'c'});
    }
}
