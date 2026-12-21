import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/**
 * Formats that ask for the zone's name or the time as an object, set in ways that link no zone
 * data, or under a locale without zone names. The route is the environment variable
 * {@code LOGGING_ROUTE}. On the JVM each prints the format; here each record prints in the
 * default format and the first one prints a notice on standard error, so no record is lost.
 * Standard error is captured and printed after the records. With {@code LOGGING_ERR} set to
 * {@code null} or {@code throws}, {@code System.err} is then null or a stream whose writes throw
 * when the notice would print, and the records still print: the logger's console handler is made
 * before that, on the captured stream.
 */
public class LoggingZoneFallback {
    private static final String FORMAT = "java.util.logging.SimpleFormatter.format";

    private static LogRecord record(long time, String message) {
        LogRecord record = new LogRecord(Level.INFO, message);
        record.setMillis(time);
        record.setLoggerName("fallback");
        record.setSourceClassName("Source");
        return record;
    }

    public static void main(String[] args) {
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        System.setErr(new PrintStream(err, true));
        Logger logger = Logger.getLogger("fallback");
        logger.setFilter(r -> {
            r.setMillis(1720000000999L);
            r.setSourceClassName("Source");
            r.setSourceMethodName("main");
            return true;
        });
        String route = System.getenv("LOGGING_ROUTE");
        switch (route) {
            case "method-reference" -> Map.of(FORMAT, "[%1$tZ] %5$s%n").forEach(System::setProperty);
            case "bifunction" -> {
                BiFunction<String, String, String> set = System::setProperty;
                set.apply(FORMAT, "time=%1$s %5$s%n");
            }
            case "set-properties" -> {
                Properties properties = new Properties();
                properties.putAll(System.getProperties());
                properties.setProperty(FORMAT, "[%1$tc] %5$s%n");
                Consumer<Properties> setAll = System::setProperties;
                setAll.accept(properties);
            }
            case "set-properties-call" -> {
                Properties properties = new Properties();
                properties.putAll(System.getProperties());
                properties.setProperty(FORMAT, "[%1$tZ] %5$s%n");
                System.setProperties(properties);
            }
            case "get-properties" -> System.getProperties().setProperty(FORMAT, "[%1$tc] %5$s%n");
            case "run-time-key" -> System.setProperty(String.join(".", "java", "util", "logging",
                    "SimpleFormatter", "format"), "[%1$tZ] %5$s%n");
            case "option" -> {
            }
            case "locale" -> {
                System.setProperty(FORMAT, "[%1$tc] %5$s%n");
                Locale.setDefault(Locale.GERMANY);
            }
            case "root-locale" -> {
                System.setProperty(FORMAT, "[%1$tZ] %5$s%n");
                Locale.setDefault(Locale.ROOT);
            }
            case "environment-locale" -> System.setProperty(FORMAT, "[%1$tc] %5$s%n");
            case "format-locale" -> {
                System.setProperty(FORMAT, "[%1$tZ] %5$s%n");
                Locale.setDefault(Locale.Category.FORMAT, Locale.UK);
            }
            default -> throw new IllegalArgumentException(route);
        }
        // The root logger's console handler is made now, with the format set above and the
        // captured standard error.
        System.out.println("handlers: " + logger.getParent().getHandlers().length);
        String errMode = System.getenv("LOGGING_ERR");
        if ("null".equals(errMode)) {
            System.setErr(null);
        } else if ("throws".equals(errMode)) {
            System.setErr(new PrintStream(new OutputStream() {
                @Override
                public void write(int b) {
                    throw new IllegalStateException("write refused");
                }
            }));
        }
        SimpleFormatter formatter = new SimpleFormatter();
        System.out.print(formatter.format(record(0L, "one")));
        System.out.print(formatter.format(record(1700000000123L, "two")));
        System.out.print(formatter.format(record(-315619200000L, "three")));
        logger.info("four");
        logger.info("five");
        System.out.print("-- standard error\n" + err);
    }
}
