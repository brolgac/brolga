package java.util.concurrent;

/** Something to act on after a delay. Its order agrees with its delay. */
public interface Delayed extends Comparable<Delayed> {
    /** The delay that is left; zero or less once it has passed. */
    long getDelay(TimeUnit unit);
}
