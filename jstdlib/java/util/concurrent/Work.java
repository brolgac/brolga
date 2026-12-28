package java.util.concurrent;

/** An entry of a {@link TaskQueue}: a plain {@code Runnable}, or a {@link ForkJoinTask}'s place. */
abstract class Work {
    /** The queue the entry is in; null when it is in none. */
    TaskQueue queue;
    Work older;
    Work newer;

    /** Runs the entry on a worker. A task keeps what it throws; a {@code Runnable}'s goes on. */
    abstract void run();

    /** Called as the entry is added to a queue. */
    void entered() {
    }

    /** Called as the entry is taken out of its queue. */
    void left() {
    }

    /** Cancels an entry that will not run. */
    abstract void cancel();

    /** The entry as a task, for the methods that hand queued work to the program. */
    abstract ForkJoinTask<?> task();

    static final class Plain extends Work {
        private final Runnable runnable;

        Plain(Runnable runnable) {
            this.runnable = runnable;
        }

        @Override
        void run() {
            runnable.run();
        }

        @Override
        void cancel() {
        }

        @Override
        ForkJoinTask<?> task() {
            return ForkJoinTask.adapt(runnable);
        }
    }
}
