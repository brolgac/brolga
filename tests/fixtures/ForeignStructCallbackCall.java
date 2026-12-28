import java.lang.foreign.*;
import java.lang.invoke.*;
import static java.lang.foreign.ValueLayout.*;

public class ForeignStructCallbackCall {
    static Arena libraryArena;
    static Arena inputArena;
    static Arena stubArena;
    static Arena resultArena;
    static Arena stateArena;

    static void close(Arena arena, String name) {
        try {
            arena.close();
            System.out.println(name + " closed");
        } catch (IllegalStateException expected) {
            System.out.println(name + " held");
        }
    }

    static int callback(int a, int b) {
        System.gc();
        close(libraryArena, "function");
        close(stubArena, "callback");
        close(inputArena, "value");
        if (stateArena != null) {
            close(stateArena, "state");
            close(resultArena, "result");
        }
        return a + b;
    }

    static void run(boolean large) throws Throwable {
        Linker linker = Linker.nativeLinker();
        libraryArena = Arena.ofConfined();
        inputArena = Arena.ofConfined();
        stubArena = Arena.ofConfined();
        stateArena = large ? Arena.ofConfined() : null;
        try (Arena outputArena = Arena.ofConfined()) {
            resultArena = outputArena;
            GroupLayout shape = large
                    ? MemoryLayout.structLayout(JAVA_LONG, JAVA_LONG, JAVA_LONG)
                    : MemoryLayout.structLayout(JAVA_INT, JAVA_INT);
            var descriptor = FunctionDescriptor.of(shape, shape, ADDRESS);
            var library = SymbolLookup.libraryLookup(System.getenv("FOREIGN_LIB"), libraryArena);
            var function = library.findOrThrow(large ? "struct_callback_big" : "struct_callback");
            Linker.Option[] options = large
                    ? new Linker.Option[] {Linker.Option.captureCallState("errno")}
                    : new Linker.Option[0];
            var handle = linker.downcallHandle(descriptor, options).bindTo(function);
            var target = MethodHandles.lookup().findStatic(ForeignStructCallbackCall.class, "callback",
                    MethodType.methodType(int.class, int.class, int.class));
            var stub = linker.upcallStub(target, FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT), stubArena);
            var input = inputArena.allocate(shape);
            if (large) {
                input.set(JAVA_LONG, 0, 12L);
                input.set(JAVA_LONG, 8, -5L);
                input.set(JAVA_LONG, 16, 42L);
                var state = stateArena.allocate(Linker.Option.captureStateLayout());
                MemorySegment output = (MemorySegment) handle.invokeExact(
                        (SegmentAllocator) outputArena, state, input, stub);
                System.out.println(output.get(JAVA_LONG, 0) + " " + output.get(JAVA_LONG, 8)
                        + " " + output.get(JAVA_LONG, 16) + " errno " + state.get(JAVA_INT, 0));
            } else {
                input.set(JAVA_INT, 0, 12);
                input.set(JAVA_INT, 4, -5);
                MemorySegment output = (MemorySegment) handle.invokeExact((SegmentAllocator) outputArena, input, stub);
                System.out.println(output.get(JAVA_INT, 0) + " " + output.get(JAVA_INT, 4));
            }
        } finally {
            for (Arena arena : new Arena[] {libraryArena, inputArena, stubArena, stateArena}) {
                if (arena != null && arena.scope().isAlive()) arena.close();
            }
        }
    }

    public static void main(String[] args) throws Throwable {
        run(false);
        run(true);
    }
}
