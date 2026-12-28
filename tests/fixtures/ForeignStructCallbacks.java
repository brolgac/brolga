import java.lang.foreign.*;
import java.lang.invoke.*;
import static java.lang.foreign.ValueLayout.*;

public class ForeignStructCallbacks {
    static int take(MemorySegment value) { return 0; }
    static MemorySegment give() { return MemorySegment.NULL; }

    public static void main(String[] args) throws Throwable {
        Linker linker = Linker.nativeLinker();
        var lookup = MethodHandles.lookup();
        var pair = MemoryLayout.structLayout(JAVA_INT, JAVA_INT);
        MethodHandle take = lookup.findStatic(ForeignStructCallbacks.class, "take",
                MethodType.methodType(int.class, MemorySegment.class));
        MethodHandle give = lookup.findStatic(ForeignStructCallbacks.class, "give",
                MethodType.methodType(MemorySegment.class));
        for (int i = 0; i < 2; i++) {
            try {
                linker.upcallStub(i == 0 ? take : give,
                        i == 0 ? FunctionDescriptor.of(JAVA_INT, pair) : FunctionDescriptor.of(pair),
                        Arena.global());
                throw new AssertionError("accepted a struct callback");
            } catch (UnsupportedOperationException e) {
                System.out.println(e.getMessage());
            }
        }
    }
}
