package java.util.concurrent;

/** A scheduled action that an executor runs. */
public interface RunnableScheduledFuture<V> extends RunnableFuture<V>, ScheduledFuture<V> {
    /** Whether the action may run again after it has run. */
    boolean isPeriodic();
}
