import java.util.logging.Logger;

/**
 * {@code %tc} in the format property, from a logger call. The filter pins each record's time,
 * one in winter and one in summer, so the output depends only on the zone the test sets.
 */
public class LoggingTc {
    public static void main(String[] args) {
        System.setProperty("java.util.logging.SimpleFormatter.format", "[%1$tc] %5$s%n");
        Logger logger = Logger.getLogger("probe");
        long[] times = {1700000000123L, 1720000000999L};
        for (long time : times) {
            logger.setFilter(record -> {
                record.setMillis(time);
                return true;
            });
            logger.info("hello");
        }
    }
}
