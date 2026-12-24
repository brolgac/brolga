package java.lang.invoke;

import brolga.internal.Inline;
import brolga.internal.foreign.NativeLinker;
import brolga.internal.foreign.Region;
import java.lang.foreign.AddressLayout;
import java.lang.foreign.MemorySegment;

/**
 * A handle that calls a C function, and the only kind of method handle. The compiler turns each
 * {@code invokeExact} into calls of the methods here and one call to C, whose C signature it takes
 * from the call site's types. {@link #enter} first proves those types are this handle's.
 */
final class DowncallHandle extends MethodHandle {
    /** The descriptor of the type, interned, so that a call site compares references. */
    private final String key;
    /** The function, or null when each call passes it as the first argument. */
    private final Region function;
    /** The layout of a returned address, or null when the result is not one. */
    private final AddressLayout returned;

    DowncallHandle(MethodType type, Region function, AddressLayout returned) {
        super(type);
        this.key = type.descriptorString();
        this.function = function;
        this.returned = returned;
    }

    /**
     * Returns {@code handle} as the downcall handle it is, having checked that its type is the one
     * the call site has: {@code key} as a descriptor, {@code found} as a message writes it. Both
     * are literals of the call site.
     */
    @Inline
    public static DowncallHandle enter(MethodHandle handle, String key, String found) {
        DowncallHandle call = (DowncallHandle) handle;
        if (call.key != key) {
            throw wrongType(call, found);
        }
        return call;
    }

    // Out of line, as in {@link Region}.
    private static WrongMethodTypeException wrongType(DowncallHandle call, String found) {
        throw new WrongMethodTypeException("handle's method type " + call.type() + " but found " + found);
    }

    /** Whether a call passes the function as its first argument. */
    @Inline
    public boolean takesFunction() {
        return function == null;
    }

    /** The function's address, for a handle that holds it, after checking that it is still usable. */
    @Inline
    public long function() {
        return Region.argument(function);
    }

    /** The function's address from a call's first argument. */
    @Inline
    public static long passedFunction(MemorySegment passed) {
        if (passed.address() == 0) {
            throw NativeLinker.nullSymbol(passed);
        }
        return Region.argument(passed);
    }

    /** The segment for an address that C returned. */
    public MemorySegment returned(long address) {
        return Region.returned(returned, address);
    }
}
