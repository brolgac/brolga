import java.time.Duration;

/** `Thread.sleep`, the interrupt status, and which thread is current. */
public class ThreadSleep {
    interface Sleep {
        void run() throws InterruptedException;
    }

    static void attempt(String name, Sleep sleep) {
        try {
            sleep.run();
            System.out.println(name + " returns");
        } catch (InterruptedException e) {
            System.out.println(name + " interrupted: " + e.getMessage());
        } catch (IllegalArgumentException e) {
            System.out.println(name + " refused: " + e.getMessage());
        } catch (NullPointerException e) {
            System.out.println(name + " null");
        }
    }

    static void lasts(String name, long nanos, Sleep sleep) {
        long start = System.nanoTime();
        attempt(name, sleep);
        System.out.println(System.nanoTime() - start >= nanos);
    }

    public static void main(String[] args) {
        lasts("millis", 30_000_000, () -> Thread.sleep(30));
        lasts("millis and nanos", 30_999_999, () -> Thread.sleep(30, 999_999));
        lasts("over a second", 1_005_000_000, () -> Thread.sleep(1005));
        lasts("duration", 30_000_001, () -> Thread.sleep(Duration.ofNanos(30_000_001)));
        attempt("zero", () -> Thread.sleep(0));
        attempt("zero duration", () -> Thread.sleep(Duration.ZERO));
        attempt("negative duration", () -> Thread.sleep(Duration.ofSeconds(-5)));
        attempt("negative", () -> Thread.sleep(-1));
        attempt("negative nanos", () -> Thread.sleep(1, -1));
        attempt("too many nanos", () -> Thread.sleep(1, 1_000_000));
        attempt("both wrong", () -> Thread.sleep(-1, -1));
        attempt("null", () -> Thread.sleep((Duration) null));

        Thread me = Thread.currentThread();
        System.out.println(me.getName() + " " + (me == Thread.currentThread()));
        System.out.println(me.isInterrupted() + " " + Thread.interrupted());
        me.interrupt();
        System.out.println(me.isInterrupted() + " " + me.isInterrupted() + " " + Thread.interrupted() + " " + Thread.interrupted());
        me.interrupt();
        attempt("long sleep while interrupted", () -> Thread.sleep(600_000));
        System.out.println(me.isInterrupted());
        me.interrupt();
        attempt("zero while interrupted", () -> Thread.sleep(0));
        me.interrupt();
        attempt("duration while interrupted", () -> Thread.sleep(Duration.ofMinutes(10)));
        me.interrupt();
        attempt("zero duration while interrupted", () -> Thread.sleep(Duration.ZERO));
        Thread.interrupted();
        me.interrupt();
        attempt("negative duration while interrupted", () -> Thread.sleep(Duration.ofSeconds(-5)));
        attempt("bad argument while interrupted", () -> Thread.sleep(-1));
        System.out.println(Thread.interrupted());
        attempt("MIN", () -> Thread.sleep(Long.MIN_VALUE));
        attempt("MIN and zero nanos", () -> Thread.sleep(Long.MIN_VALUE, 0));
        attempt("earliest duration", () -> Thread.sleep(Duration.ofSeconds(Long.MIN_VALUE)));
        me.interrupt();
        attempt("MAX while interrupted", () -> Thread.sleep(Long.MAX_VALUE));
        me.interrupt();
        attempt("MAX and nanos while interrupted", () -> Thread.sleep(Long.MAX_VALUE, 999_999));
        me.interrupt();
        attempt("longest duration while interrupted",
                () -> Thread.sleep(Duration.ofSeconds(Long.MAX_VALUE, 999_999_999)));
        System.out.println(Thread.interrupted());

        // The usual way to pass an interrupt on.
        me.interrupt();
        try {
            Thread.sleep(10);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        System.out.println(Thread.interrupted());

        Thread other = new Thread(() -> { }, "other");
        other.interrupt();
        System.out.println(other.isInterrupted() + " " + me.isInterrupted());
        System.out.println(new Thread().getName());

        me.interrupt();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            Thread hook = Thread.currentThread();
            System.out.println(hook.getName() + " " + (hook == me) + " " + hook.isInterrupted());
            attempt("sleep in a hook", () -> Thread.sleep(10));
        }, "closer"));
    }
}
