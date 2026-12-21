import java.util.TimeZone;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/**
 * {@link SimpleFormatter}'s time in the zone's terms: {@code %tZ}, {@code %tc} and the
 * {@code ZonedDateTime} under every other conversion, in the zone the test sets and in zones set
 * by {@link TimeZone#setDefault}, which every {@code %t} conversion and the default format follow.
 * Records have fixed times, so the output depends only on the zone the test sets.
 */
public class LoggingZones {
    private static final String FORMAT = "java.util.logging.SimpleFormatter.format";

    /** Winter and summer in the northern hemisphere, the epoch, 1960 and the end of year 9999. */
    private static final long[] TIMES = {1700000000123L, 1720000000999L, 0L, -315619200000L, 253402300799999L};

    /** Formats that print the zone or the time as an object, and some the formatter refuses. */
    private static final String[] FORMATS = {
        "%1$tc|%1$tZ|%1$TZ|%1$Tc%n",
        "%1$s|%1$S%n",
        "%1$b %1$B %1$h %1$H%n",
        "[%1$-50s] [%1$12tZ] [%1$-12tZ] [%1$.10s]%n",
        "%1$tH:%1$tM %1$tz %1$tZ %<s %4$s %5$s%n",
        "%2$s %1$tZ %s %s %<tZ%n",
        "%1$d%n",
        "%1$#s%n",
        "%1$.2tZ%n",
    };

    private static final String[] ZONES = {
        "Asia/Kolkata", "PST", "EST", "GMT+05:30", "UTC", "GMT", "Europe/London", "Europe/Dublin",
        "Africa/Casablanca", "Australia/Lord_Howe", "Etc/GMT+5", "Antarctica/Troll", "America/Sao_Paulo",
        "Asia/Kathmandu", "Pacific/Chatham", "America/Indiana/Knox", "SystemV/PST8", "No/Such_Zone",
    };

    private static LogRecord record(long time) {
        LogRecord record = new LogRecord(Level.INFO, "at " + time);
        record.setMillis(time);
        record.setLoggerName("zones");
        record.setSourceClassName("Source");
        return record;
    }

    private static void formatAll(String label) {
        System.out.println("== " + label);
        SimpleFormatter defaultFormat = new SimpleFormatter();
        for (String format : FORMATS) {
            System.setProperty(FORMAT, format);
            SimpleFormatter formatter = new SimpleFormatter();
            for (long time : TIMES) {
                System.out.print(format.replace("%n", "") + " => " + formatter.format(record(time)));
            }
        }
        System.clearProperty(FORMAT);
        System.out.print(defaultFormat.format(record(TIMES[1])));
    }

    public static void main(String[] args) {
        formatAll("default zone");
        for (String zone : ZONES) {
            TimeZone.setDefault(TimeZone.getTimeZone(zone));
            formatAll(zone);
        }
        TimeZone.setDefault(null);
        formatAll("default zone again");

        // A logger call, through the console handler on standard error.
        System.setProperty(FORMAT, "%1$tc %1$s %4$s: %5$s%n");
        Logger logger = Logger.getLogger("zones");
        logger.setFilter(record -> {
            record.setMillis(TIMES[0]);
            return true;
        });
        logger.info("from a logger");
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"));
        logger.info("after setDefault");
    }
}
