package brolga.internal.foreign;

/**
 * What makes the frames of a handle that calls no C function itself. It is apart from
 * {@link Route}, its one subclass, so that a program links that only when it makes such a handle.
 */
public abstract class Router {
    /** Whether reachable code can make a routed handle; the compiler folds each test. */
    public static boolean possible() {
        throw new AssertionError("the compiler folds every Router.possible()");
    }

    public abstract CallFrame frame();

    public Router bind(java.lang.foreign.MemorySegment function) {
        throw new UnsupportedOperationException("The downcall handle has no unbound function address");
    }
}
