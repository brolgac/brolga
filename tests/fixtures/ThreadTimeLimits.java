import java.time.Duration;
import java.util.concurrent.locks.LockSupport;

/**
 * Timed calls at the edges of their range: negative, zero, `Long.MIN_VALUE` and `Long.MAX_VALUE`
 * times, and deadlines whose sum with the clock overflows. A helper thread acts on the caller
 * 30 ms after it first runs; each line says whether the call ended before or after that act, so
 * a call that returns at once and one that waits are told apart without measuring time.
 */
public class ThreadTimeLimits {
    interface Call {
        Object run(Thread helper) throws InterruptedException;
    }

    static final Object m = new Object();
    static volatile boolean acted;

    static void check(String name, boolean platform, Runnable act, Call call) {
        System.out.println(name + ": " + once(platform, act, call));
    }

    static String once(boolean platform, Runnable act, Call call) {
        acted = false;
        Runnable body = () -> {
            try {
                Thread.sleep(30);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            acted = true;
            act.run();
        };
        Thread helper = platform ? Thread.ofPlatform().start(body) : Thread.ofVirtual().start(body);
        String result;
        try {
            Object value = call.run(helper);
            result = value == null ? "returns" : "returns " + value;
        } catch (InterruptedException e) {
            result = "interrupted";
        } catch (IllegalArgumentException e) {
            result = "refused: " + e.getMessage();
        }
        boolean after = acted;
        for (;;) {
            try {
                helper.join();
                break;
            } catch (InterruptedException e) {
                // The act came after the call and interrupted this join instead.
            }
        }
        // An act that came after the call leaves an interrupt or a permit behind.
        Thread.interrupted();
        LockSupport.parkNanos(1);
        return result + (after ? " after" : " before") + " the act";
    }

    static void interrupt(String name, Call call) {
        Thread me = Thread.currentThread();
        check(name, false, me::interrupt, call);
    }

    static void unpark(String name, Call call) {
        Thread me = Thread.currentThread();
        check(name, false, () -> LockSupport.unpark(me), call);
    }

    /** A park with a limit far off. It may return for no reason, so it gets five tries to wait. */
    static void unparkLate(String name, Call call) {
        Thread me = Thread.currentThread();
        String result;
        int tries = 0;
        do {
            result = once(false, () -> LockSupport.unpark(me), call);
        } while (result.endsWith("before the act") && ++tries < 5);
        System.out.println(name + ": " + result);
    }

    static void notified(String name, Call call) {
        check(name, false, () -> {
            synchronized (m) {
                m.notifyAll();
            }
        }, call);
    }

    static void joins(String name, Call call) {
        check(name + " (virtual)", false, () -> { }, call);
        check(name + " (platform)", true, () -> { }, call);
    }

    static Object waits(long millis) throws InterruptedException {
        synchronized (m) {
            m.wait(millis);
        }
        return null;
    }

    static Object waits(long millis, int nanos) throws InterruptedException {
        synchronized (m) {
            m.wait(millis, nanos);
        }
        return null;
    }

    public static void main(String[] args) {
        Duration longest = Duration.ofSeconds(Long.MAX_VALUE, 999_999_999);
        Duration earliest = Duration.ofSeconds(Long.MIN_VALUE);

        interrupt("sleep(-1)", h -> { Thread.sleep(-1); return null; });
        interrupt("sleep(MIN)", h -> { Thread.sleep(Long.MIN_VALUE); return null; });
        interrupt("sleep(MIN, 0)", h -> { Thread.sleep(Long.MIN_VALUE, 0); return null; });
        interrupt("sleep(0)", h -> { Thread.sleep(0); return null; });
        interrupt("sleep(0, 1)", h -> { Thread.sleep(0, 1); return null; });
        interrupt("sleep(MAX)", h -> { Thread.sleep(Long.MAX_VALUE); return null; });
        interrupt("sleep(MAX, 999999)", h -> { Thread.sleep(Long.MAX_VALUE, 999_999); return null; });
        interrupt("sleep(-1 ns)", h -> { Thread.sleep(Duration.ofNanos(-1)); return null; });
        interrupt("sleep(earliest)", h -> { Thread.sleep(earliest); return null; });
        interrupt("sleep(longest)", h -> { Thread.sleep(longest); return null; });

        joins("join(-1)", h -> { h.join(-1); return null; });
        joins("join(MIN)", h -> { h.join(Long.MIN_VALUE); return null; });
        joins("join(MIN, 0)", h -> { h.join(Long.MIN_VALUE, 0); return null; });
        joins("join(0)", h -> { h.join(0); return h.isAlive(); });
        joins("join(0, 1)", h -> { h.join(0, 1); return h.isAlive(); });
        joins("join(1)", h -> { h.join(1); return h.isAlive(); });
        joins("join(MAX)", h -> { h.join(Long.MAX_VALUE); return h.isAlive(); });
        joins("join(MAX, 999999)", h -> { h.join(Long.MAX_VALUE, 999_999); return h.isAlive(); });
        joins("join(-1 ns)", h -> h.join(Duration.ofNanos(-1)));
        joins("join(zero)", h -> h.join(Duration.ZERO));
        joins("join(earliest)", h -> h.join(earliest));
        joins("join(1 ns)", h -> h.join(Duration.ofNanos(1)));
        joins("join(longest)", h -> h.join(longest));

        notified("wait(-1)", h -> waits(-1));
        notified("wait(MIN)", h -> waits(Long.MIN_VALUE));
        notified("wait(MIN, 0)", h -> waits(Long.MIN_VALUE, 0));
        notified("wait(0, 1000000)", h -> waits(0, 1_000_000));
        notified("wait(0)", h -> waits(0));
        notified("wait(0, 1)", h -> waits(0, 1));
        notified("wait(1)", h -> waits(1));
        notified("wait(MAX)", h -> waits(Long.MAX_VALUE));
        notified("wait(MAX, 999999)", h -> waits(Long.MAX_VALUE, 999_999));

        unpark("parkNanos(-1)", h -> { LockSupport.parkNanos(-1); return null; });
        unpark("parkNanos(MIN)", h -> { LockSupport.parkNanos(Long.MIN_VALUE); return null; });
        unpark("parkNanos(0)", h -> { LockSupport.parkNanos(0); return null; });
        unpark("parkNanos(1)", h -> { LockSupport.parkNanos(1); return null; });
        unparkLate("parkNanos(MAX)", h -> { LockSupport.parkNanos(Long.MAX_VALUE); return null; });
        unparkLate("parkNanos(blocker, MAX)", h -> { LockSupport.parkNanos("b", Long.MAX_VALUE); return null; });
        unpark("parkUntil(MIN)", h -> { LockSupport.parkUntil(Long.MIN_VALUE); return null; });
        unpark("parkUntil(-1)", h -> { LockSupport.parkUntil(-1); return null; });
        unpark("parkUntil(0)", h -> { LockSupport.parkUntil(0); return null; });
        unpark("parkUntil(now - 1)", h -> { LockSupport.parkUntil(System.currentTimeMillis() - 1); return null; });
        unparkLate("parkUntil(MAX)", h -> { LockSupport.parkUntil(Long.MAX_VALUE); return null; });
        unpark("parkUntil(blocker, MIN)", h -> { LockSupport.parkUntil("b", Long.MIN_VALUE); return null; });
        unparkLate("parkUntil(blocker, MAX)", h -> { LockSupport.parkUntil("b", Long.MAX_VALUE); return null; });
    }
}
