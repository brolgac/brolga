package brolga.internal;

/** The system properties of the common fork/join pool. */
public final class PoolSettings {
    public static final int PARALLELISM = 0;
    public static final int MAXIMUM_SPARES = 1;
    public static final int THREAD_FACTORY = 2;
    public static final int EXCEPTION_HANDLER = 3;

    /** What stands for a property that is not set, or is not a number. */
    public static final long ABSENT = Long.MIN_VALUE;

    private PoolSettings() {
    }

    public static String name(int which) {
        String prefix = "java.util.concurrent.ForkJoinPool.common.";
        return prefix + switch (which) {
            case PARALLELISM -> "parallelism";
            case MAXIMUM_SPARES -> "maximumSpares";
            case THREAD_FACTORY -> "threadFactory";
            default -> "exceptionHandler";
        };
    }

    /**
     * The number an {@code int} property holds, or 0 for a property that names a class;
     * {@link #ABSENT} when there is no value or it is not such a number.
     */
    public static long parse(int which, String value) {
        if (value == null) {
            return ABSENT;
        }
        if (which >= THREAD_FACTORY) {
            return 0;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return ABSENT;
        }
    }

    /**
     * What {@link #parse} gives for the value the program was started with. For a program that
     * cannot change its properties, this needs none of {@code Properties}.
     */
    public static native long launched(int which);
}
