package brolga.internal;

/**
 * What {@code LockSupport} and {@link ShutdownHooks} reach on a {@code Thread} that the public
 * API does not expose: its task, its blocker, its uncaught report, the start of a hook and the
 * end of {@code main}. {@code Thread}'s constructor sets {@link #threads}, so a reader must hold
 * a {@code Thread} before it reads the field. Java reads a call's target before its arguments.
 */
public abstract class ThreadAccess {
    public static ThreadAccess threads;

    /** The live task of {@code thread}, as {@link Scheduler} names it, or -1 when it is not alive. */
    public abstract long task(Thread thread);

    public abstract Object blocker(Thread thread);

    public abstract void setBlocker(Thread thread, Object blocker);

    /** Hands what escaped {@code thread} to its handler, or prints it. */
    public abstract void dispatchUncaught(Thread thread, Throwable thrown);

    /**
     * As {@link #dispatchUncaught(Thread, Throwable)}, with {@code pools} in place of the thread's
     * own choice unless it is null. The handler's own failure is reported only if asked for.
     */
    public abstract void dispatchPooled(Thread thread, Thread.UncaughtExceptionHandler pools,
            Throwable thrown, boolean reportFailure);

    /** Starts {@code thread} as {@code Thread.start} does, past any override of it. */
    public abstract void startThread(Thread thread);

    /** Stores what {@code hook} inherited, before it runs on the stack of another thread. */
    public abstract void startInheritance(Thread hook);

    /** Starts {@code hook} as a shutdown hook's task, unless it was started before. */
    public abstract void startHook(Thread hook);

    /** Marks the thread "main" as ended, in a program without threads whose {@code main} returned. */
    public abstract void endMain();
}
