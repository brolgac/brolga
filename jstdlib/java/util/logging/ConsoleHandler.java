package java.util.logging;

/** Publishes records to {@code System.err}, flushing after each, at level {@code INFO}. */
public class ConsoleHandler extends StreamHandler {
    public ConsoleHandler() {
        setOutputStream(System.err);
    }

    @Override
    public void publish(LogRecord record) {
        super.publish(record);
        flush();
    }

    /** Flushes without closing {@code System.err}. */
    @Override
    public void close() {
        flush();
    }
}
