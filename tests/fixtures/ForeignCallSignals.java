import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.util.Arrays;
import static java.lang.foreign.ValueLayout.*;

// Stop signals that find the program in C, and one that finds it elsewhere. MODE picks the case.
// Every mode but "unhooked" registers a hook.
public class ForeignCallSignals {
    static final Linker LINKER = Linker.nativeLinker();
    static final SymbolLookup LIBRARY =
            SymbolLookup.libraryLookup(System.getenv("FOREIGN_SIGNALS"), Arena.global());

    static final MethodHandle WAIT = handle("wait_for_input", FunctionDescriptor.ofVoid());
    static final MethodHandle FOREVER = handle("forever", FunctionDescriptor.ofVoid());
    static final MethodHandle DEEP = handle("deep_forever", FunctionDescriptor.ofVoid(JAVA_LONG));
    static final MethodHandle THREAD =
            handle("signalled_from_a_thread", FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT));

    static final MethodHandle OBSERVE =
            handle("observe_signals", FunctionDescriptor.ofVoid(JAVA_INT));
    static final MethodHandle ANNOUNCE_SPIN = handle("announce_spin", FunctionDescriptor.ofVoid());
    static final MethodHandle SPIN = handle("spin", FunctionDescriptor.ofVoid());
    static final MethodHandle MERGED = handle("merged_signals", FunctionDescriptor.ofVoid());

    static final MethodHandle CAPTURING = handle(
            "forever", FunctionDescriptor.ofVoid(), Linker.Option.captureCallState("errno"));

    static MethodHandle handle(String name, FunctionDescriptor descriptor, Linker.Option... options) {
        return LINKER.downcallHandle(LIBRARY.findOrThrow(name), descriptor, options);
    }

    static void say(String line) {
        System.out.println(line);
    }

    public static void main(String[] args) throws Throwable {
        String mode = System.getenv("MODE");
        if (!mode.equals("unhooked")) {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> hook(mode)));
        }
        if (!mode.equals("unhooked")) {
            OBSERVE.invokeExact(mode.equals("library") ? 3 : mode.startsWith("gc") ? 2 : 0);
        }
        System.gc();
        switch (mode) {
            case "gcBoth", "gcBetween" -> {
                allocateGarbage();
                if (mode.equals("gcBetween")) {
                    WAIT.invokeExact();
                }
                collect();
            }
            case "merged" -> MERGED.invokeExact(); // merged in main
            case "equal" -> FOREVER.invokeExact(); // equal in main
            case "capturing" -> CAPTURING.invokeExact(Arena.global().allocate(4)); // stuck with errno
            case "stuck" -> FOREVER.invokeExact(); // stuck in main
            case "deep" -> DEEP.invokeExact(900_000L); // deep in main
            case "frameless" -> {
                ANNOUNCE_SPIN.invokeExact();
                SPIN.invokeExact(); // spinning in main
            }
            case "exitStuck" -> System.exit(3);
            case "loading" -> System.load(System.getenv("FOREIGN_HANGS"));
            case "thread" -> THREAD.invokeExact(0, 2); // sent in main
            case "directed" -> THREAD.invokeExact(1, 2); // sent to itself in main
            case "threadOnce" -> THREAD.invokeExact(0, 1);
            case "directedOnce" -> THREAD.invokeExact(1, 1);
            case "library" -> {
                int[] values = new int[6_000_000];
                for (int i = 0; i < values.length; i++) {
                    values[i] = i * 31 % 1000;
                }
                say("sorting");
                Arrays.sort(values);
                sorted = values;
            }
            case "computing" -> {
                Thread computing = new Thread(ForeignCallSignals::compute);
                computing.start();
                computing.join();
            }
            default -> WAIT.invokeExact();
        }
        System.gc();
        callReturned = true;
        while (true) {
            Thread.sleep(10);
        }
    }

    // Long enough for two signals to come before the runtime is reached again.
    static void compute() {
        int[] values = new int[6_000_000];
        for (int i = 0; i < values.length; i++) {
            values[i] = i * 31 % 1000;
        }
        say("computing");
        Arrays.sort(values);
        while (true) {
            Thread.onSpinWait();
        }
    }

    static byte[] garbage;
    static int[] sorted;
    static boolean collected;
    static boolean callReturned;

    static void allocateGarbage() {
        garbage = new byte[32_000_000];
        say("allocated " + garbage.length);
    }

    static void collect() {
        garbage = null;
        System.gc();
        collected = true;
    }

    static void hook(String mode) {
        // A pending stop may prevent a print in main, so report its completion here.
        if (collected) {
            say("collected");
        }
        if (sorted != null) {
            say("sorted " + sorted[sorted.length - 1]);
        }
        if (callReturned) {
            say("returned");
        }
        say("hook");
        try {
            switch (mode) {
                case "between", "betweenStuck" -> {
                    WAIT.invokeExact();
                    if (mode.equals("betweenStuck")) {
                        say("again");
                        FOREVER.invokeExact(); // stuck in the hook
                    }
                }
                case "exitStuck" -> FOREVER.invokeExact(); // stuck at exit
                case "javaHook" -> say("read " + System.in.read());
                default -> {
                }
            }
        } catch (Throwable e) {
            say("hook failed " + e);
        }
        say("hook done");
    }
}
