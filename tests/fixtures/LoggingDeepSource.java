import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

public class LoggingDeepSource {
    private static String read(LogRecord record, int depth) {
        if (depth == 0) {
            return record.getSourceClassName() + "#" + record.getSourceMethodName();
        }
        return read(record, depth - 1);
    }

    public static void main(String[] args) {
        Logger logger = Logger.getLogger("deep-source");
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override public void publish(LogRecord record) {
                int depth = Integer.parseInt(record.getMessage());
                System.out.println(depth + ": " + read(record, depth));
            }
            @Override public void flush() {}
            @Override public void close() {}
        });
        for (int depth : new int[] {0, 1023, 1024, 1025, 5000}) {
            logger.info(Integer.toString(depth));
        }
    }
}
