import java.lang.foreign.*;
import java.lang.invoke.*;
import java.nio.file.Path;

public class X87 {
    static final Linker LINKER = Linker.nativeLinker();
    static MethodHandle word;
    static MethodHandle wideSum;

    static String maths() {
        double x = 0.1;
        for (int i = 0; i < 50; i++) {
            x = Math.sin(x) + Math.exp(x / 7) * Math.log(x + 2) + Math.pow(x, 1.3) + Math.sqrt(x) + Math.atan2(x, 3);
            x = Math.abs(Math.sin(x)) * 0.9 + 0.05 + 1.0 / 3;
        }
        return x + " " + Double.parseDouble("0.1234567890123456789e-3") + " " + (float) x + " "
                + String.format("%.17g %a", x, x) + " " + new java.math.BigDecimal(x).toString().length()
                + " " + (long) (x * 1e15) + " " + Math.cbrt(x) + " " + Math.tan(x) + " " + Math.hypot(x, 2);
    }

    static long now() {
        try {
            return (long) word.invokeExact();
        } catch (Throwable e) {
            throw new RuntimeException(e);
        }
    }

    static long inside(long w) {
        System.out.println("  inside word same as set: " + (now() == w));
        System.out.println("  inside: " + maths());
        return 7;
    }

    public static void main(String[] args) throws Throwable {
        try (Arena arena = Arena.ofShared()) {
            SymbolLookup lib = SymbolLookup.libraryLookup(Path.of(args[0]), arena);
            FunctionDescriptor step = FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG);
            word = LINKER.downcallHandle(lib.findOrThrow("x87_word"), FunctionDescriptor.of(ValueLayout.JAVA_LONG));
            wideSum = LINKER.downcallHandle(lib.findOrThrow("wide_sum"), FunctionDescriptor.of(ValueLayout.JAVA_DOUBLE));
            MethodHandle withWord = LINKER.downcallHandle(lib.findOrThrow("with_word"),
                    FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG));
            MethodHandle leave = LINKER.downcallHandle(lib.findOrThrow("leave_word"),
                    FunctionDescriptor.ofVoid(ValueLayout.JAVA_LONG));
            MemorySegment stub = LINKER.upcallStub(
                    MethodHandles.lookup().findStatic(X87.class, "inside", MethodType.methodType(long.class, long.class)),
                    step, arena);
            long start = now();
            System.err.println("start word: 0x" + Long.toHexString(start) + " wide sum " + (double) wideSum.invokeExact());
            System.out.println("outside: " + maths());
            // 0x007f: 24-bit precision. 0x0f7f: round toward zero, 64-bit. 0x0c7f: toward zero, 24-bit.
            for (long w : new long[] {0x007f, 0x0f7f, 0x0c7f, 0x027f, 0x037f}) {
                long r = (long) withWord.invokeExact(stub, w);
                System.out.println("word 0x" + Long.toHexString(w) + ": callback gave " + (r & 0xffffffffL)
                        + ", word after the callback is the one set: " + ((r >>> 32) == w)
                        + ", word back in Java is the first: " + (now() == start));
                System.out.println("after: " + maths());
            }
            leave.invokeExact(0x0c7fL);
            System.out.println("left changed, word kept: " + (now() == 0x0c7fL));
            System.out.println("left changed: " + maths());
            Thread t = new Thread(() -> {
                System.out.println("new thread starts with the first word: " + (now() == start));
                System.out.println("new thread: " + maths());
            });
            t.start();
            t.join();
            System.out.println("main still has the changed word: " + (now() == 0x0c7fL));
            leave.invokeExact(start);
        }
    }
}
