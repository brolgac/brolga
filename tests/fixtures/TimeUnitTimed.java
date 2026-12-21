import java.util.concurrent.TimeUnit;

/**
 * {@link TimeUnit#timedWait} and {@link TimeUnit#timedJoin}: non-positive timeouts return without
 * checking the target, ownership or interrupt status; positive timeouts check and wait with
 * sub-millisecond excess nanoseconds preserved and saturating conversions at {@code Long.MAX_VALUE}.
 */
public class TimeUnitTimed {
    interface Throwing {
        void run() throws Throwable;
    }

    static final Object LOCK = new Object();
    static volatile boolean acted;

    static void check(String name, Throwing body) {
        boolean was = Thread.currentThread().isInterrupted();
        try {
            body.run();
            System.out.println(name + ": returns (interrupted=" + Thread.interrupted() + ", was=" + was + ")");
        } catch (NullPointerException e) {
            String msg = e.getMessage();
            boolean implicit = msg == null || msg.startsWith("Cannot invoke");
            System.out.println(name + ": NullPointerException implicit=" + implicit
                    + " (interrupted=" + Thread.interrupted() + ", was=" + was + ")");
        } catch (Throwable t) {
            System.out.println(name + ": " + t.getClass().getName() + ": " + t.getMessage()
                    + " (interrupted=" + Thread.interrupted() + ", was=" + was + ")");
        }
    }

    static void waitExpectTimeout(String name, TimeUnit unit, long timeout) {
        acted = false;
        Thread helper = new Thread(() -> {
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                return;
            }
            acted = true;
            synchronized (LOCK) {
                LOCK.notifyAll();
            }
        });
        String result;
        boolean after;
        synchronized (LOCK) {
            helper.start();
            try {
                unit.timedWait(LOCK, timeout);
                result = "returns";
            } catch (InterruptedException e) {
                result = "interrupted";
            }
            after = acted;
        }
        helper.interrupt();
        joinQuietly(helper);
        System.out.println(name + ": " + result + (after ? " after" : " before") + " the act");
    }

    static void waitExpectAct(String name, TimeUnit unit, long timeout, boolean interrupt) {
        acted = false;
        Thread me = Thread.currentThread();
        Thread helper = new Thread(() -> {
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            acted = true;
            if (interrupt) {
                me.interrupt();
            } else {
                synchronized (LOCK) {
                    LOCK.notifyAll();
                }
            }
        });
        String result;
        boolean after;
        synchronized (LOCK) {
            helper.start();
            try {
                unit.timedWait(LOCK, timeout);
                result = "returns";
            } catch (InterruptedException e) {
                result = "interrupted: " + e.getMessage();
            }
            after = acted;
        }
        joinQuietly(helper);
        boolean leftInterrupted = Thread.interrupted();
        System.out.println(name + ": " + result + (after ? " after" : " before")
                + " the act (interrupted=" + leftInterrupted + ")");
    }

    static void joinExpectTimeout(String name, boolean platform, TimeUnit unit, long timeout) {
        acted = false;
        Runnable body = () -> {
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                return;
            }
            acted = true;
        };
        Thread helper = platform ? Thread.ofPlatform().start(body) : Thread.ofVirtual().start(body);
        String result;
        boolean after;
        boolean alive;
        try {
            unit.timedJoin(helper, timeout);
            result = "returns";
        } catch (InterruptedException e) {
            result = "interrupted";
        }
        after = acted;
        alive = helper.isAlive();
        helper.interrupt();
        joinQuietly(helper);
        System.out.println(name + ": " + result + " alive=" + alive
                + (after ? " after" : " before") + " the act");
    }

    static void joinExpectFinish(String name, boolean platform, TimeUnit unit, long timeout) {
        acted = false;
        Runnable body = () -> {
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            acted = true;
        };
        Thread helper = platform ? Thread.ofPlatform().start(body) : Thread.ofVirtual().start(body);
        String result;
        boolean after;
        boolean alive;
        try {
            unit.timedJoin(helper, timeout);
            result = "returns";
        } catch (InterruptedException e) {
            result = "interrupted";
        }
        after = acted;
        alive = helper.isAlive();
        joinQuietly(helper);
        System.out.println(name + ": " + result + " alive=" + alive
                + (after ? " after" : " before") + " the act");
    }

    static void joinExpectInterrupt(String name, boolean platform, TimeUnit unit, long timeout) {
        acted = false;
        Thread me = Thread.currentThread();
        Runnable body = () -> {
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                return;
            }
            acted = true;
        };
        Thread helper = platform ? Thread.ofPlatform().start(body) : Thread.ofVirtual().start(body);
        Thread interrupter = new Thread(() -> {
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            acted = true;
            me.interrupt();
        });
        interrupter.start();
        String result;
        boolean after;
        try {
            unit.timedJoin(helper, timeout);
            result = "returns";
        } catch (InterruptedException e) {
            result = "interrupted: " + e.getMessage();
        }
        after = acted;
        helper.interrupt();
        joinQuietly(helper);
        joinQuietly(interrupter);
        boolean leftInterrupted = Thread.interrupted();
        System.out.println(name + ": " + result + (after ? " after" : " before")
                + " the act (interrupted=" + leftInterrupted + ")");
    }

    static void joinQuietly(Thread t) {
        for (;;) {
            try {
                t.join();
                return;
            } catch (InterruptedException e) {
                // Retry until the helper ends.
            }
        }
    }

    public static void main(String[] args) {
        Object unowned = new Object();
        Thread unstarted = new Thread(() -> {});
        Thread ended = new Thread(() -> {});
        ended.start();
        joinQuietly(ended);

        long[] nonPositive = {Long.MIN_VALUE, -1L, 0L};
        for (long t : nonPositive) {
            check("timedWait(null, " + t + ")", () -> TimeUnit.MILLISECONDS.timedWait(null, t));
            check("timedJoin(null, " + t + ")", () -> TimeUnit.MILLISECONDS.timedJoin(null, t));
            check("timedWait(unowned, " + t + ")", () -> TimeUnit.MILLISECONDS.timedWait(unowned, t));
            Thread.currentThread().interrupt();
            check("timedWait(unowned, " + t + ") intr", () -> TimeUnit.MILLISECONDS.timedWait(unowned, t));
            synchronized (LOCK) {
                Thread.currentThread().interrupt();
                check("timedWait(owned, " + t + ") intr", () -> TimeUnit.MILLISECONDS.timedWait(LOCK, t));
            }
            Thread.currentThread().interrupt();
            check("timedJoin(unstarted, " + t + ") intr", () -> TimeUnit.MILLISECONDS.timedJoin(unstarted, t));
            Thread.currentThread().interrupt();
            check("timedJoin(ended, " + t + ") intr", () -> TimeUnit.MILLISECONDS.timedJoin(ended, t));
        }

        for (TimeUnit unit : TimeUnit.values()) {
            check("timedWait(null, 0) " + unit, () -> unit.timedWait(null, 0));
            check("timedJoin(null, 0) " + unit, () -> unit.timedJoin(null, 0));
            check("timedWait(null, 1) " + unit, () -> unit.timedWait(null, 1));
            check("timedJoin(null, 1) " + unit, () -> unit.timedJoin(null, 1));
        }

        check("timedWait(unowned, 1ms)", () -> TimeUnit.MILLISECONDS.timedWait(unowned, 1));
        check("timedWait(unowned, 1ns)", () -> TimeUnit.NANOSECONDS.timedWait(unowned, 1));
        check("timedWait(unowned, 999us)", () -> TimeUnit.MICROSECONDS.timedWait(unowned, 999));
        Thread.currentThread().interrupt();
        check("timedWait(unowned, 1ms) intr", () -> TimeUnit.MILLISECONDS.timedWait(unowned, 1));

        synchronized (LOCK) {
            Thread.currentThread().interrupt();
            check("timedWait(owned, 1ms) intr", () -> TimeUnit.MILLISECONDS.timedWait(LOCK, 1));
            Thread.currentThread().interrupt();
            check("timedWait(owned, 1ns) intr", () -> TimeUnit.NANOSECONDS.timedWait(LOCK, 1));
            Thread.currentThread().interrupt();
            check("timedWait(owned, 999us) intr", () -> TimeUnit.MICROSECONDS.timedWait(LOCK, 999));
        }

        Thread.currentThread().interrupt();
        check("timedJoin(unstarted, 10ms) intr", () -> TimeUnit.MILLISECONDS.timedJoin(unstarted, 10));
        Thread.currentThread().interrupt();
        check("timedJoin(ended, 10ms) intr", () -> TimeUnit.MILLISECONDS.timedJoin(ended, 10));

        Thread aliveForCheck = new Thread(() -> {
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                return;
            }
        });
        aliveForCheck.start();
        Thread.currentThread().interrupt();
        check("timedJoin(alive, 0ms) intr", () -> TimeUnit.MILLISECONDS.timedJoin(aliveForCheck, 0));
        Thread.currentThread().interrupt();
        check("timedJoin(alive, -1ms) intr", () -> TimeUnit.MILLISECONDS.timedJoin(aliveForCheck, -1));
        Thread.currentThread().interrupt();
        check("timedJoin(alive, 1000ms) intr", () -> TimeUnit.MILLISECONDS.timedJoin(aliveForCheck, 1000));
        aliveForCheck.interrupt();
        joinQuietly(aliveForCheck);

        waitExpectTimeout("wait 1ns", TimeUnit.NANOSECONDS, 1);
        waitExpectTimeout("wait 999us", TimeUnit.MICROSECONDS, 999);
        waitExpectTimeout("wait 1500000ns", TimeUnit.NANOSECONDS, 1_500_000);
        waitExpectTimeout("wait 1500us", TimeUnit.MICROSECONDS, 1_500);
        waitExpectTimeout("wait 1ms", TimeUnit.MILLISECONDS, 1);

        waitExpectAct("wait notify 5000ms", TimeUnit.MILLISECONDS, 5_000, false);
        waitExpectAct("wait notify 5s", TimeUnit.SECONDS, 5, false);
        waitExpectAct("wait notify MAX ns", TimeUnit.NANOSECONDS, Long.MAX_VALUE, false);
        waitExpectAct("wait notify MAX us", TimeUnit.MICROSECONDS, Long.MAX_VALUE, false);
        waitExpectAct("wait notify MAX d", TimeUnit.DAYS, Long.MAX_VALUE, false);
        waitExpectAct("wait interrupted 5000ms", TimeUnit.MILLISECONDS, 5_000, true);

        for (boolean platform : new boolean[]{false, true}) {
            String kind = platform ? "platform" : "virtual";
            joinExpectTimeout("join " + kind + " 1ns", platform, TimeUnit.NANOSECONDS, 1);
            joinExpectTimeout("join " + kind + " 999us", platform, TimeUnit.MICROSECONDS, 999);
            joinExpectTimeout("join " + kind + " 1500000ns", platform, TimeUnit.NANOSECONDS, 1_500_000);
            joinExpectTimeout("join " + kind + " 1500us", platform, TimeUnit.MICROSECONDS, 1_500);
            joinExpectTimeout("join " + kind + " 1ms", platform, TimeUnit.MILLISECONDS, 1);

            joinExpectFinish("join " + kind + " 5000ms", platform, TimeUnit.MILLISECONDS, 5_000);
            joinExpectFinish("join " + kind + " 5s", platform, TimeUnit.SECONDS, 5);
            joinExpectFinish("join " + kind + " MAX ns", platform, TimeUnit.NANOSECONDS, Long.MAX_VALUE);
            joinExpectFinish("join " + kind + " MAX us", platform, TimeUnit.MICROSECONDS, Long.MAX_VALUE);
            joinExpectFinish("join " + kind + " MAX d", platform, TimeUnit.DAYS, Long.MAX_VALUE);

            joinExpectInterrupt("join " + kind + " interrupted 5000ms", platform, TimeUnit.MILLISECONDS, 5_000);
        }
    }
}
