package java.lang.invoke;

import brolga.internal.foreign.Region;
import java.lang.foreign.AddressLayout;
import java.lang.foreign.MemorySegment;

/**
 * Something that can be called with the types of its {@link #type()}. The compiler turns each
 * {@code invokeExact} into a check of the type and the call, so this class declares no method for
 * it. The only handles are those {@code java.lang.foreign.Linker} makes.
 */
public abstract class MethodHandle {
    private final MethodType type;

    MethodHandle(MethodType type) {
        this.type = type;
    }

    /** For the linker in {@code brolga.internal.foreign}: a handle that calls a C function. */
    public static MethodHandle __jrtDowncall(MethodType type, MemorySegment function, AddressLayout returned) {
        return new DowncallHandle(type, (Region) function, returned);
    }

    public MethodType type() {
        return type;
    }

    @Override
    public String toString() {
        return "MethodHandle" + type;
    }
}
