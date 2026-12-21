package java.util.concurrent;

/** What a future does when it completes: a dependent stage runs, or a waiting thread wakes. */
abstract class Completion {
    Completion prev;
    Completion next;

    /** Returns the completions of another future that this one completed, or null. */
    abstract Completions fire();
}
