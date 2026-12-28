import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import static java.lang.foreign.ValueLayout.*;

/** Variable arguments of every kind that C takes them in, in registers and past them, and errno. */
public class ForeignVariableNumbers {
    static final Linker LINKER = Linker.nativeLinker();

    static MethodHandle handle(String name, FunctionDescriptor descriptor, Linker.Option... options) {
        return LINKER.downcallHandle(LINKER.defaultLookup().findOrThrow(name), descriptor, options);
    }

    public static void main(String[] args) throws Throwable {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment out = arena.allocate(400);
            MethodHandle mixed = handle("snprintf",
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_LONG, ADDRESS, JAVA_INT, JAVA_DOUBLE, JAVA_LONG, ADDRESS),
                    Linker.Option.firstVariadicArg(3));
            int length = (int) mixed.invokeExact(out, 400L, arena.allocateFrom("%d %.3f %ld %s"),
                    -7, 2.5, Long.MIN_VALUE, arena.allocateFrom("text"));
            System.out.println(length + " " + out.getString(0));

            MethodHandle many = handle("snprintf",
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_LONG, ADDRESS,
                            JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_LONG,
                            JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE,
                            JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_INT),
                    Linker.Option.firstVariadicArg(3));
            length = (int) many.invokeExact(out, 400L,
                    arena.allocateFrom("%d %d %d %d %d %d %d %ld %g %g %g %g %g %g %g %g %g %g %d"),
                    1, -2, 3, -4, 5, -6, 7, -8L, 1.5, 2.5, 3.5, 4.5, 5.5, 6.5, 7.5, 8.5, 9.5, 10.5, -11);
            System.out.println(length + " " + out.getString(0));

            StructLayout state = Linker.Option.captureStateLayout();
            MemorySegment captured = arena.allocate(state);
            MethodHandle close = handle("close", FunctionDescriptor.of(JAVA_INT, JAVA_INT),
                    Linker.Option.captureCallState("errno"));
            int result = (int) close.invokeExact(captured, -1);
            System.out.println(result + " errno "
                    + captured.get(JAVA_INT, state.byteOffset(MemoryLayout.PathElement.groupElement("errno"))));
        }
    }
}
