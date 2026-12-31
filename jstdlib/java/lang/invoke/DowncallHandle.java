package java.lang.invoke;

import brolga.internal.Inline;
import brolga.internal.foreign.CallFrame;
import brolga.internal.foreign.NativeLinker;
import brolga.internal.foreign.Region;
import java.lang.foreign.AddressLayout;
import java.lang.foreign.MemorySegment;

/**
 * A handle that calls a C function. The compiler turns each
 * {@code invokeExact} into a direct call when {@link #frame} returns null, and otherwise a call
 * through that frame.
 */
class DowncallHandle extends MethodHandle {
    /** The interned descriptor for direct calls, or null for routed calls. */
    private final String key;
    /** The function of a direct handle, or {@link MemorySegment#NULL} when it holds none. */
    private final Region function;
    private final boolean passed;
    /** The layout of a returned address, or null when the result is not one. */
    private final AddressLayout returned;

    DowncallHandle(MethodType type, Region function, AddressLayout returned) {
        super(type);
        this.key = type.descriptorString();
        // Chosen first: a store after a branch in the constructor would make the field look mutable.
        Region held = function == null ? (Region) MemorySegment.NULL : function;
        this.function = held;
        this.passed = function == null;
        this.returned = returned;
    }

    DowncallHandle(MethodType type) {
        super(type);
        this.key = null;
        this.function = (Region) MemorySegment.NULL;
        this.passed = false;
        this.returned = null;
    }

    @Inline
    public static DowncallHandle enter(MethodHandle handle) {
        return (DowncallHandle) handle;
    }

    @Inline
    public static DowncallHandle enter(MethodHandle handle, String key, String found) {
        DowncallHandle call = (DowncallHandle) handle;
        if (call.key != key) {
            throw wrongType(call, found);
        }
        return call;
    }

    @Inline
    public static DowncallHandle enterAmong(MethodHandle handle, String key, String found) {
        if (handle != null && !(handle instanceof DowncallHandle)) {
            throw wrongType(handle, found);
        }
        return enter(handle, key, found);
    }

    @Inline
    public static DowncallHandle castAmong(MethodHandle handle, String found) {
        if (handle != null && !(handle instanceof DowncallHandle)) {
            throw wrongType(handle, found);
        }
        return enter(handle);
    }

    /** Checks the site's type; null means this handle calls C directly. */
    @Inline
    public CallFrame frame(String key, String found) {
        if (this.key != key) {
            throw wrongType(this, found);
        }
        return null;
    }

    private static WrongMethodTypeException wrongType(MethodHandle handle, String found) {
        throw new WrongMethodTypeException("handle's method type " + handle.type() + " but found " + found);
    }

    // Out of line, as in {@link Region}.
    static WrongMethodTypeException wrongType(DowncallHandle call, String found) {
        throw new WrongMethodTypeException("handle's method type " + call.type() + " but found " + found);
    }

    /** Whether a call passes the function as its first argument. */
    @Inline
    public boolean takesFunction() {
        return passed;
    }

    /**
     * The function's address, after checking that it is still usable. A call site asks every
     * handle, and one that takes the function as an argument answers 0.
     */
    @Inline
    public long function() {
        return Region.argument(function);
    }

    /** Keeps the library of the function the handle holds until {@link #releaseFunction}. */
    @Inline
    public void acquireFunction() {
        Region.acquire(function);
    }

    @Inline
    public void releaseFunction() {
        Region.release(function);
    }

    /** Refuses a call's first argument as the function when it is null or at address 0. */
    @Inline
    public static void requireSymbol(MemorySegment passed) {
        if (((Region) passed).isNull()) {
            throw NativeLinker.nullSymbol(passed);
        }
    }

    @Override
    protected MethodHandle __jrtBound(Object x) {
        if (!passed || type().parameterCount() == 0 || type().parameterType(0) != MemorySegment.class) {
            throw unbindable();
        }
        return new BoundDowncallHandle(type().dropParameterTypes(0, 1), (MemorySegment) x, returned);
    }

    static UnsupportedOperationException unbindable() {
        return new UnsupportedOperationException(
                "bindTo of a downcall handle binds only the address of the function it takes as its first argument");
    }

    /** The segment for an address that C returned. */
    public MemorySegment returned(long address) {
        return Region.returned(returned, address);
    }
}
