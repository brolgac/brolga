/**
 * A second thread waits for a class while its initializer runs on another, and is interrupted
 * meanwhile. The wait cannot be interrupted: the waiter returns with the initialized class, or
 * with a NoClassDefFoundError after a failure, and keeps its interrupt status. The threads are
 * platform threads on the JVM side, where an initializer pins the only carrier.
 */
public class TaskClassInitWaits {
    static boolean fail = true;
    static volatile boolean started;
    static volatile boolean released;
    static volatile boolean waiting;

    static class Gate {
        static int value;

        static {
            started = true;
            while (!released) {
                Tasks.yieldNow();
            }
            value = 11;
        }
    }

    static class FailingGate {
        static int value;

        static {
            started = true;
            while (!released) {
                Tasks.yieldNow();
            }
            if (fail) {
                throw new IllegalStateException("gate");
            }
        }
    }

    interface Request {
        int run();
    }

    static String attempt(Request request) {
        try {
            return "value " + request.run();
        } catch (Throwable t) {
            return t.getClass().getName() + ": " + t.getMessage();
        }
    }

    static void round(String name, Request request) {
        started = false;
        released = false;
        waiting = false;
        String[] out = new String[2];
        Thread[] waiter = new Thread[1];
        Tasks.startPlatform(() -> out[0] = "owner " + attempt(request));
        Tasks.startPlatform(() -> {
            while (!started) {
                Tasks.yieldNow();
            }
            waiter[0] = Thread.currentThread();
            waiting = true;
            String result = attempt(request);
            out[1] = "waiter " + result + ", interrupted " + Thread.interrupted();
        });
        while (!waiting) {
            Tasks.yieldNow();
        }
        for (int i = 0; i < 50; i++) {
            Tasks.yieldNow();
        }
        waiter[0].interrupt();
        released = true;
        while (Tasks.live() > 0) {
            Tasks.yieldNow();
        }
        System.out.println(name + ": " + out[0] + "; " + out[1]);
    }

    public static void main(String[] args) {
        round("succeeds", () -> Gate.value);
        round("fails", () -> FailingGate.value);
    }
}
