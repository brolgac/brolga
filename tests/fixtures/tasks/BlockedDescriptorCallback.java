import java.io.FileInputStream;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** A callback from C waits on descriptors while another thread would tick, as in {@link BlockedDescriptor}. */
public class BlockedDescriptorCallback {
    private static volatile boolean done;
    private static String callbackPath;

    /** Waits for each kind of call inside a callback from C, which keeps the thread. */
    private static int compare(MemorySegment first, MemorySegment second) {
        if (callbackPath == null) {
            return 0;
        }
        byte[] bytes = new byte[64];
        try {
            say("in callback");
            say("read " + describe(bytes, System.in.read(bytes)));
            try (FileInputStream in = new FileInputStream(callbackPath)) {
                say("opened");
            }
            System.out.write(letters(1 << 20));
            System.out.flush();
            say("wrote");
        } catch (IOException e) {
            say("threw " + e.getClass().getName());
        }
        callbackPath = null;
        return 0;
    }

    private static void ticker() {
        Thread ticker = new Thread(() -> {
            while (!done) {
                System.err.println("tick");
                try {
                    Thread.sleep(5);
                } catch (InterruptedException e) {
                    return;
                }
            }
        });
        ticker.setDaemon(true);
        ticker.start();
    }

    private static void say(String text) {
        System.err.println(text);
    }

    private static String describe(byte[] bytes, int n) {
        return n < 0 ? "end" : new String(bytes, 0, n, StandardCharsets.UTF_8);
    }

    private static byte[] letters(int length) {
        byte[] bytes = new byte[length];
        Arrays.fill(bytes, (byte) 'x');
        return bytes;
    }

    private static void sortInC() throws Exception {
        Linker linker = Linker.nativeLinker();
        try (Arena arena = Arena.ofConfined()) {
            MethodHandle qsort = linker.downcallHandle(
                    linker.defaultLookup().find("qsort").orElseThrow(),
                    FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.JAVA_LONG,
                            ValueLayout.JAVA_LONG, ValueLayout.ADDRESS));
            MethodHandle compare = MethodHandles.lookup().findStatic(BlockedDescriptorCallback.class, "compare",
                    MethodType.methodType(int.class, MemorySegment.class, MemorySegment.class));
            MemorySegment stub = linker.upcallStub(compare,
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
                    arena);
            try {
                qsort.invokeExact(arena.allocate(ValueLayout.JAVA_INT, 2), 2L, 4L, stub);
            } catch (Throwable e) {
                throw new AssertionError(e);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        ticker();
        say("waiting");
        callbackPath = args[1];
        sortInC();
        done = true;
    }
}
