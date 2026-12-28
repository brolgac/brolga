import java.lang.foreign.*;
import java.lang.invoke.*;
import static java.lang.foreign.ValueLayout.*;

public class ForeignComputedStructs {
    static MemorySegment call(MethodHandle handle, SegmentAllocator allocator, MemorySegment value) throws Throwable {
        return (MemorySegment) handle.invokeExact(allocator, value);
    }

    public static void main(String[] args) throws Throwable {
        Linker linker = Linker.nativeLinker();
        try (Arena arena = Arena.ofConfined()) {
            var library = SymbolLookup.libraryLookup(System.getenv("FOREIGN_LIB"), arena);
            GroupLayout[] layouts = {
                MemoryLayout.structLayout(JAVA_INT, JAVA_INT),
                MemoryLayout.structLayout(JAVA_FLOAT, JAVA_FLOAT, JAVA_FLOAT),
                MemoryLayout.structLayout(JAVA_LONG, JAVA_LONG, JAVA_LONG)
            };
            String[] names = {"echo_pair", "echo_point", "echo_big"};
            for (int i = 0; i < layouts.length; i++) {
                GroupLayout shape = layouts[i];
                var descriptor = FunctionDescriptor.of(shape, shape);
                var handle = linker.downcallHandle(library.findOrThrow(names[i]), descriptor);
                MemorySegment input = arena.allocate(shape);
                for (int b = 0; b < shape.byteSize(); b++) input.set(JAVA_BYTE, b, (byte) (b * 3 + 1));
                MemorySegment result = call(handle, arena, input);
                System.out.println(result.mismatch(input));
            }
        }
    }
}
