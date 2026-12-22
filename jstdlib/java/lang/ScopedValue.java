package java.lang;

import java.util.Arrays;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * A key that {@link Carrier#run} and {@link Carrier#call} bind to a value for as long as their
 * operation runs, on the thread that runs it.
 *
 * <p>Each thread reaches its own bindings only, and starts with none. The JDK shares bindings
 * with the threads of a {@code StructuredTaskScope}, which this library does not have.
 */
public final class ScopedValue<T> {
    /** What {@link #find} returns for a key with no binding, unlike a key bound to null. */
    private static final Object UNBOUND = new Object();

    /** Each thread's {@link Bindings}, made at its first {@code run} or {@code call}. */
    private static final ThreadLocal<Bindings> BINDINGS = new ThreadLocal<>();

    private ScopedValue() {
    }

    public static <T> ScopedValue<T> newInstance() {
        return new ScopedValue<>();
    }

    public static <T> Carrier where(ScopedValue<T> key, T value) {
        return new Carrier(new Object[] {Objects.requireNonNull(key), value});
    }

    @SuppressWarnings("unchecked")
    public T get() {
        Object value = find();
        if (value == UNBOUND) {
            throw new NoSuchElementException("ScopedValue not bound");
        }
        return (T) value;
    }

    public boolean isBound() {
        return find() != UNBOUND;
    }

    @SuppressWarnings("unchecked")
    public T orElse(T other) {
        Objects.requireNonNull(other);
        Object value = find();
        return value == UNBOUND ? other : (T) value;
    }

    @SuppressWarnings("unchecked")
    public <X extends Throwable> T orElseThrow(Supplier<? extends X> exceptionSupplier) throws X {
        Objects.requireNonNull(exceptionSupplier);
        Object value = find();
        if (value == UNBOUND) {
            throw exceptionSupplier.get();
        }
        return (T) value;
    }

    @Override
    public int hashCode() {
        return super.hashCode();
    }

    /** The value of the innermost binding of this key on the running thread. */
    private Object find() {
        Bindings bindings = BINDINGS.get();
        if (bindings != null) {
            for (Scope scope = bindings.innermost; scope != null; scope = scope.outer) {
                int at = indexOf(scope.mappings, this);
                if (at >= 0) {
                    return scope.mappings[at + 1];
                }
            }
        }
        return UNBOUND;
    }

    /** Where {@code key} is in {@code mappings}, keys and values in turn, or -1. */
    private static int indexOf(Object[] mappings, ScopedValue<?> key) {
        for (int i = 0; i < mappings.length; i += 2) {
            if (mappings[i] == key) {
                return i;
            }
        }
        return -1;
    }

    @FunctionalInterface
    public interface CallableOp<T, X extends Throwable> {
        T call() throws X;
    }

    public static final class Carrier {
        /** Keys and values in turn. No key is there twice, and the array never changes. */
        private final Object[] mappings;

        private Carrier(Object[] mappings) {
            this.mappings = mappings;
        }

        public <T> Carrier where(ScopedValue<T> key, T value) {
            Objects.requireNonNull(key);
            int at = indexOf(mappings, key);
            if (at < 0) {
                at = mappings.length;
            }
            Object[] added = Arrays.copyOf(mappings, Math.max(mappings.length, at + 2));
            added[at] = key;
            added[at + 1] = value;
            return new Carrier(added);
        }

        @SuppressWarnings("unchecked")
        public <T> T get(ScopedValue<T> key) {
            Objects.requireNonNull(key);
            int at = indexOf(mappings, key);
            if (at < 0) {
                throw new NoSuchElementException("No mapping present");
            }
            return (T) mappings[at + 1];
        }

        public <R, X extends Throwable> R call(CallableOp<? extends R, X> op) throws X {
            Objects.requireNonNull(op);
            Bindings bindings = Bindings.ofRunningThread();
            Scope outer = bindings.enter(mappings);
            try {
                return op.call();
            } finally {
                bindings.innermost = outer;
            }
        }

        public void run(Runnable op) {
            Objects.requireNonNull(op);
            Bindings bindings = Bindings.ofRunningThread();
            Scope outer = bindings.enter(mappings);
            try {
                op.run();
            } finally {
                bindings.innermost = outer;
            }
        }
    }

    /** What one {@code run} or {@code call} binds, and the scope it runs in. */
    private static final class Scope {
        final Object[] mappings;
        final Scope outer;

        Scope(Object[] mappings, Scope outer) {
            this.mappings = mappings;
            this.outer = outer;
        }
    }

    /**
     * One thread's innermost scope. A {@code run} or {@code call} holds on to this object, so
     * that leaving its scope is one field store. A store cannot fail, also when the operation
     * used up the stack or the heap.
     */
    private static final class Bindings {
        Scope innermost;

        static Bindings ofRunningThread() {
            Bindings bindings = BINDINGS.get();
            if (bindings == null) {
                bindings = new Bindings();
                BINDINGS.set(bindings);
            }
            return bindings;
        }

        /** Enters a scope that binds {@code mappings}, and returns the one to go back to. */
        Scope enter(Object[] mappings) {
            Scope outer = innermost;
            innermost = new Scope(mappings, outer);
            return outer;
        }
    }
}
