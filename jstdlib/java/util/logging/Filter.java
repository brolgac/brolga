package java.util.logging;

/** Decides, beyond the level, whether a logger or handler publishes a record. */
@FunctionalInterface
public interface Filter {
    boolean isLoggable(LogRecord record);
}
