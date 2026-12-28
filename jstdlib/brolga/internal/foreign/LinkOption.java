package brolga.internal.foreign;

import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.StructLayout;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.util.Objects;

/** The options of the linker. */
public abstract class LinkOption implements Linker.Option {
    /** The places of the kinds of option, of which a call takes one each. */
    static final int VARIADIC = 0;
    static final int CAPTURE = 1;
    static final int CRITICAL = 2;
    static final int KINDS = 3;

    public static Linker.Option firstVariadicArg(int index) {
        return new Variadic(index);
    }

    public static Linker.Option captureCallState(String[] names) {
        boolean errno = false;
        // Each name in turn: a null one before an unknown one after it, and after one before it.
        for (int i = 0; i < names.length; i++) {
            String name = Objects.requireNonNull(names[i]);
            if (!name.equals("errno")) {
                throw new IllegalArgumentException("Unknown name: " + name + ", must be one of: [errno]");
            }
            errno = true;
        }
        return new Capture(errno);
    }

    public static StructLayout captureStateLayout() {
        return State.LAYOUT;
    }

    public static Linker.Option critical(boolean allowHeapAccess) {
        return allowHeapAccess ? Critical.ALLOWING : Critical.REFUSING;
    }

    abstract int kind();

    /** Throws if the option does not fit a call of {@code signature}. */
    void check(Signature signature) {
    }

    /**
     * For the option that makes arguments variable ones, the index of the first. Throws unless C
     * can take each of them.
     */
    int firstVariable(Signature signature) {
        throw new IllegalStateException();
    }

    /** The handle of a call that this option routes, for one that does. */
    MethodHandle link(Region function, Signature signature, int variadic, boolean captures, boolean errno) {
        throw new IllegalStateException();
    }

    static final class Variadic extends LinkOption {
        final int index;

        private Variadic(int index) {
            this.index = index;
        }

        @Override
        int kind() {
            return VARIADIC;
        }

        @Override
        void check(Signature signature) {
            if (index < 0 || index > signature.arity()) {
                throw new IllegalArgumentException(
                        "Index '" + index + "' not in bounds for descriptor: " + signature.unnamed());
            }
        }

        /** C promotes a variable argument narrower than an int or a double, so none is one. */
        @Override
        int firstVariable(Signature signature) {
            for (int i = index; i < signature.arity(); i++) {
                MemoryLayout argument = signature.argument(i);
                if (argument instanceof Scalar value
                        && (value.size < 4 || value.size == 4 && value.floating())) {
                    throw new IllegalArgumentException("Invalid variadic argument layout: " + value.unnamed());
                }
            }
            return index;
        }

        @Override
        MethodHandle link(Region function, Signature signature, int variadic, boolean captures, boolean errno) {
            return Route.link(function, signature, variadic, captures, errno);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Variadic variadic && variadic.index == index;
        }

        @Override
        public int hashCode() {
            return index;
        }

        @Override
        public String toString() {
            return "FirstVariadicArg[index=" + index + "]";
        }
    }

    static final class Capture extends LinkOption {
        final boolean errno;

        private Capture(boolean errno) {
            this.errno = errno;
        }

        @Override
        int kind() {
            return CAPTURE;
        }

        @Override
        MethodHandle link(Region function, Signature signature, int variadic, boolean captures, boolean errno) {
            return Route.link(function, signature, variadic, captures, errno);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Capture capture && capture.errno == errno;
        }

        @Override
        public int hashCode() {
            return errno ? 1 : 0;
        }

        @Override
        public String toString() {
            return errno ? "CaptureCallState[errno]" : "CaptureCallState[]";
        }
    }

    /**
     * Marks a short call that must not call back into Java.
     */
    static final class Critical extends LinkOption {
        static final Critical ALLOWING = new Critical("ALLOW_HEAP");
        static final Critical REFUSING = new Critical("DONT_ALLOW_HEAP");

        @Override
        MethodHandle link(Region function, Signature signature, int variadic, boolean captures, boolean errno) {
            return Route.link(function, signature, variadic, captures, errno, true, this == ALLOWING);
        }

        private final String name;

        private Critical(String name) {
            this.name = name;
        }

        @Override
        int kind() {
            return CRITICAL;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** Apart, so that only a program that asks for the layout makes a struct. */
    private static final class State {
        static final StructLayout LAYOUT = Group.struct(ValueLayout.JAVA_INT.withName("errno"));
    }
}
