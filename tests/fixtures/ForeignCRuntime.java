import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;

import static java.lang.foreign.ValueLayout.*;

/** Functions of the C library that return a struct or take variable arguments, and that Windows has too. */
public class ForeignCRuntime {
    static final Linker LINKER = Linker.nativeLinker();

    static MethodHandle find(String name, FunctionDescriptor type, Linker.Option... options) {
        return LINKER.downcallHandle(LINKER.defaultLookup().findOrThrow(name), type, options);
    }

    public static void main(String[] args) throws Throwable {
        try (Arena arena = Arena.ofConfined()) {
            var pair = MemoryLayout.structLayout(JAVA_INT, JAVA_INT);
            var div = find("div", FunctionDescriptor.of(pair, JAVA_INT, JAVA_INT));
            var parts = (MemorySegment) div.invokeExact((SegmentAllocator) arena, 17, 5);
            System.out.println("div " + parts.get(JAVA_INT, 0) + " " + parts.get(JAVA_INT, 4));

            var text = arena.allocate(128);
            var few = find("sprintf",
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_DOUBLE),
                    Linker.Option.firstVariadicArg(2));
            int length = (int) few.invokeExact(text, arena.allocateFrom("%d and %.2f"), 7, 1.5);
            System.out.println(length + " " + text.getString(0));

            // The last ones travel on the stack.
            var many = find("sprintf",
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_DOUBLE, JAVA_INT, JAVA_DOUBLE,
                            ADDRESS, JAVA_DOUBLE, JAVA_INT),
                    Linker.Option.firstVariadicArg(2));
            length = (int) many.invokeExact(text, arena.allocateFrom("%.1f %d %.3f %s %.2f %x"), -0.5, -3, 2.125,
                    arena.allocateFrom("text"), 1e6, 255);
            System.out.println(length + " " + text.getString(0));
        }
    }
}
