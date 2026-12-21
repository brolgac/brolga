package brolga.internal;

import java.util.Locale;

/**
 * The zone in which {@code java.util.logging.SimpleFormatter} prints a record's time. This base
 * zone is the one the C library selects from {@code TZ} or {@code /etc/localtime}, which is the
 * default zone until a program sets another. It has no names and no {@code ZonedDateTime}, and it
 * takes the time as numbers, so it reaches no {@code java.time} class.
 *
 * <p>{@link JavaTimeLogZone} takes its place, and from then on the default zone of
 * {@code java.time} is used. That happens when the program calls {@code System.setProperty} with
 * the format property's name as a constant key and a value that can ask for {@code %tZ},
 * {@code %tc} or the time as an object (the compiler sends such calls to {@link #setProperty}), or
 * calls {@code TimeZone.setDefault}. The subclass is instantiated only there, so a program that
 * does neither links none of {@code java.time}'s zones or names. A format that needs them and
 * reaches the program another way makes this zone throw {@link Unavailable}, and the formatter
 * then prints the record in its default format.
 */
public class LogZone {
    private static LogZone current = new LogZone();

    LogZone() {
    }

    public static LogZone current() {
        return current;
    }

    /** Uses {@code java.time}'s default zone from now on. */
    public static void useJavaTime() {
        if (!(current instanceof JavaTimeLogZone)) {
            current = new JavaTimeLogZone();
        }
    }

    /** {@code System.setProperty}, for a call that may set a format which needs zone names. */
    public static String setProperty(String key, String value) {
        useJavaTime();
        return System.setProperty(key, value);
    }

    /** The zone's offset from UTC at {@code epochSecond}, in seconds. */
    public int offsetSeconds(long epochSecond) {
        return utcOffset(epochSecond);
    }

    /** What {@code %tZ} prints for the zone at the time, in {@code locale}. */
    public String abbreviation(long epochSecond, int nano, Locale locale) {
        throw unlinked();
    }

    /** The time as the argument the format's conversions other than {@code %t} receive. */
    public Object dateTime(long epochSecond, int nano) {
        throw unlinked();
    }

    private static Unavailable unlinked() {
        return new Unavailable("zone data not linked, using default format\n  link: System.setProperty("
                + "\"java.util.logging.SimpleFormatter.format\", ...) or TimeZone.setDefault");
    }

    /**
     * The zone cannot give what a format asks for. The message is the notice the formatter prints
     * once on standard error, after {@code SimpleFormatter: }, before it falls back to its default
     * format: what is missing on one line, and how to get it on the next.
     */
    public static final class Unavailable extends RuntimeException {
        Unavailable(String message) {
            super(message);
        }
    }

    private static native int utcOffset(long epochSecond);
}
