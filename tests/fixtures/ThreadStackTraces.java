import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.Arrays;

/**
 * Every frame of a trace taken on a started thread, library frames included, which the trace rule
 * of the other tests leaves out. Lines and modules are dropped, as the library's differ.
 */
public class ThreadStackTraces {
    static void print(String label, StackTraceElement[] frames) {
        System.out.println("== " + label);
        for (StackTraceElement frame : frames) {
            System.out.println("  " + frame.getClassName() + "." + frame.getMethodName());
        }
    }

    static void both() {
        print("throwable", new Throwable().getStackTrace());
        // `Thread.stackTrace` is a helper of ours below `getStackTrace`, which is left out here.
        print("current thread", Arrays.stream(Thread.currentThread().getStackTrace())
                .filter(frame -> !frame.getMethodName().equals("stackTrace"))
                .toArray(StackTraceElement[]::new));
    }

    static void fail() {
        throw new IllegalStateException("thrown on a thread");
    }

    public static void main(String[] args) throws InterruptedException {
        start(new Thread(ThreadStackTraces::both));
        start(new Thread() {
            @Override
            public void run() {
                both();
            }
        });
        PrintStream err = System.err;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        System.setErr(new PrintStream(bytes, true));
        start(new Thread(ThreadStackTraces::fail, "failing"));
        System.setErr(err);
        System.out.println("== uncaught");
        bytes.toString().lines()
                .forEach(line -> System.out.println(line.replaceFirst("\\(.*", "")
                        .replace("java.base/", "")));
    }

    static void start(Thread thread) throws InterruptedException {
        thread.start();
        thread.join();
    }
}
