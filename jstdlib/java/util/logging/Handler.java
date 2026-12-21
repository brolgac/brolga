package java.util.logging;

import java.util.Objects;

/** Receives log records from a {@link Logger} and publishes them somewhere. */
public abstract class Handler {
    private Level level = Level.ALL;
    private Formatter formatter;
    private Filter filter;
    private ErrorManager errorManager = new ErrorManager();

    protected Handler() {
    }

    public abstract void publish(LogRecord record);

    public abstract void flush();

    public abstract void close() throws SecurityException;

    public synchronized void setFormatter(Formatter newFormatter) throws SecurityException {
        formatter = Objects.requireNonNull(newFormatter);
    }

    public Formatter getFormatter() {
        return formatter;
    }

    public synchronized void setFilter(Filter newFilter) throws SecurityException {
        filter = newFilter;
    }

    public Filter getFilter() {
        return filter;
    }

    public synchronized void setErrorManager(ErrorManager em) {
        errorManager = Objects.requireNonNull(em);
    }

    public ErrorManager getErrorManager() {
        return errorManager;
    }

    /** Passes a failure to the error manager, which cannot fail the logging call. */
    protected void reportError(String msg, Exception ex, int code) {
        try {
            errorManager.error(msg, ex, code);
        } catch (Exception failure) {
            System.err.println("Handler.reportError caught:");
            failure.printStackTrace();
        }
    }

    public synchronized void setLevel(Level newLevel) throws SecurityException {
        level = Objects.requireNonNull(newLevel);
    }

    public Level getLevel() {
        return level;
    }

    /**
     * Whether the record's level reaches this handler's level, which must not be {@code OFF}, and
     * the filter, if any, accepts it.
     */
    public boolean isLoggable(LogRecord record) {
        int levelValue = getLevel().intValue();
        if (record == null || record.getLevel().intValue() < levelValue || levelValue == Level.OFF.intValue()) {
            return false;
        }
        return filter == null || filter.isLoggable(record);
    }
}
