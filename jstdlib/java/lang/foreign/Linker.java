package java.lang.foreign;

import brolga.internal.foreign.LinkOption;
import brolga.internal.foreign.NativeLinker;
import java.lang.invoke.MethodHandle;
import java.util.Map;

/** Calls C functions under the platform's C calling convention. */
public interface Linker {
    static Linker nativeLinker() {
        return NativeLinker.INSTANCE;
    }

    MethodHandle downcallHandle(MemorySegment address, FunctionDescriptor function, Option... options);

    default MethodHandle downcallHandle(FunctionDescriptor function, Option... options) {
        return NativeLinker.unbound(function, options);
    }

    MemorySegment upcallStub(MethodHandle target, FunctionDescriptor function, Arena arena, Option... options);

    SymbolLookup defaultLookup();

    Map<String, MemoryLayout> canonicalLayouts();

    /** How a call differs from a plain one. */
    interface Option {
        /** The arguments from {@code index} on are the variable ones of the C function. */
        static Option firstVariadicArg(int index) {
            return LinkOption.firstVariadicArg(index);
        }

        /**
         * A call then takes a segment of {@link #captureStateLayout()} after the function and the
         * allocator, and writes the named values of C's state to it. The one name is
         * {@code errno}.
         */
        static Option captureCallState(String... capturedState) {
            return LinkOption.captureCallState(capturedState);
        }

        static StructLayout captureStateLayout() {
            return LinkOption.captureStateLayout();
        }

        /** The function is short and calls no Java. */
        static Option critical(boolean allowHeapAccess) {
            return LinkOption.critical(allowHeapAccess);
        }
    }
}
