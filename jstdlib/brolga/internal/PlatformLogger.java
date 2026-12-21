package brolga.internal;

import java.util.ResourceBundle;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * The logger {@code System.getLogger} returns. It publishes to the {@code java.util.logging}
 * logger of the same name, with the level mapping {@code System.Logger.Level} documents. The
 * record carries the bundle a call passes, and the formatter looks the message up in it.
 *
 * <p>A logger made with a bundle passes that bundle from the three {@code String} message forms
 * only. By probe, the {@code Supplier} and {@code Object} forms and an explicit null bundle
 * localize nothing, and two such loggers are equal only when they are the same object.
 */
public final class PlatformLogger implements System.Logger {
    private final Logger backing;
    private final ResourceBundle bundle;

    public PlatformLogger(String name, ResourceBundle bundle) {
        backing = Logger.getLogger(name);
        this.bundle = bundle;
    }

    @Override
    public String getName() {
        return backing.getName();
    }

    @Override
    public boolean isLoggable(Level level) {
        return backing.isLoggable(julLevel(level));
    }

    @Override
    public void log(Level level, ResourceBundle bundle, String msg, Throwable thrown) {
        java.util.logging.Level mapped = julLevel(level);
        if (backing.isLoggable(mapped)) {
            LogRecord record = new LogRecord(mapped, msg);
            record.setResourceBundle(bundle);
            record.setThrown(thrown);
            publish(record);
        }
    }

    @Override
    public void log(Level level, ResourceBundle bundle, String format, Object... params) {
        java.util.logging.Level mapped = julLevel(level);
        if (backing.isLoggable(mapped)) {
            LogRecord record = new LogRecord(mapped, format);
            record.setResourceBundle(bundle);
            record.setParameters(params);
            publish(record);
        }
    }

    @Override
    public void log(Level level, String msg) {
        log(level, bundle, msg, (Object[]) null);
    }

    @Override
    public void log(Level level, String msg, Throwable thrown) {
        log(level, bundle, msg, thrown);
    }

    @Override
    public void log(Level level, String format, Object... params) {
        log(level, bundle, format, params);
    }

    @Override
    public boolean equals(Object other) {
        return other == this || bundle == null && other instanceof PlatformLogger logger
                && logger.bundle == null && logger.backing == backing;
    }

    @Override
    public int hashCode() {
        return backing.hashCode();
    }

    private void publish(LogRecord record) {
        record.setLoggerName(backing.getName());
        backing.log(record);
    }

    private static java.util.logging.Level julLevel(Level level) {
        return switch (level) {
            case ALL -> java.util.logging.Level.ALL;
            case TRACE -> java.util.logging.Level.FINER;
            case DEBUG -> java.util.logging.Level.FINE;
            case INFO -> java.util.logging.Level.INFO;
            case WARNING -> java.util.logging.Level.WARNING;
            case ERROR -> java.util.logging.Level.SEVERE;
            case OFF -> java.util.logging.Level.OFF;
        };
    }

    // LogRecord finds the first caller of the logging call in progress whose class is not a
    // System.Logger, such as this one.

    /** The source frame, or -1 if no logging call or caller remains. */
    public static native long sourceFrame();

    public static native String frameClass(long frame);

    public static native String frameMethod(long frame);
}
