import java.util.concurrent.locks.LockSupport;

/**
 * Parks and interrupts between threads: permits, blockers, what an interrupt ends and keeps, an
 * ended thread whose task number a later one reuses, and a notify that an interrupt must not
 * lose (JLS 17.2.4). Every wait for another thread's state spins, so nothing depends on timing.
 */
public class ThreadPark {
    static final Object m = new Object();
    static volatile String a = "-";

    static void p(String s) {
        System.out.println(s);
    }

    static long ms(long t0) {
        return (System.nanoTime() - t0) / 1_000_000;
    }

    static void await(Thread t, Thread.State state) {
        while (t.getState() != state) {
            Thread.onSpinWait();
        }
    }

    public static void main(String[] args) throws Exception {
        Thread me = Thread.currentThread();
        LockSupport.parkNanos(0);
        LockSupport.parkNanos(-1);
        LockSupport.parkUntil(System.currentTimeMillis() - 1000);
        LockSupport.parkUntil(0);
        p("non-positive times return");
        long t0 = System.nanoTime();
        LockSupport.parkNanos(20_000_000);
        p("parkNanos waits its time " + (ms(t0) >= 19));
        t0 = System.nanoTime();
        LockSupport.parkUntil(System.currentTimeMillis() + 20);
        p("parkUntil waits " + (ms(t0) >= 15));
        LockSupport.unpark(me);
        LockSupport.park();
        p("a permit given first ends the park");
        LockSupport.unpark(me);
        LockSupport.unpark(me);
        LockSupport.park();
        t0 = System.nanoTime();
        LockSupport.parkNanos(20_000_000);
        p("permits do not add up " + (ms(t0) >= 19));
        me.interrupt();
        LockSupport.park();
        LockSupport.park("again");
        p("park while interrupted returns and keeps the status " + Thread.interrupted());
        LockSupport.unpark(null);
        p("unpark(null) does nothing");
        try {
            LockSupport.getBlocker(null);
        } catch (NullPointerException e) {
            p("getBlocker(null) " + e);
        }
        LockSupport.setCurrentBlocker("current");
        p("setCurrentBlocker " + LockSupport.getBlocker(me));
        LockSupport.setCurrentBlocker(null);

        Thread fresh = new Thread(() -> {
            long t = System.nanoTime();
            LockSupport.parkNanos(20_000_000);
            p("unpark before start gives no permit " + (ms(t) >= 19));
        });
        LockSupport.unpark(fresh);
        fresh.start();
        fresh.join();
        LockSupport.unpark(fresh);
        p("unpark of an ended thread does nothing");

        for (Thread t : new Thread[] {
                Thread.ofVirtual().unstarted(() -> LockSupport.park("vb")),
                new Thread(() -> LockSupport.park("pb"))}) {
            t.start();
            await(t, Thread.State.WAITING);
            p("blocker while parked " + LockSupport.getBlocker(t) + " " + t.getState());
            LockSupport.unpark(t);
            t.join();
            p("blocker after " + LockSupport.getBlocker(t));
        }
        Thread timed = Thread.ofVirtual().start(() -> LockSupport.parkNanos("nb", 10_000_000_000L));
        await(timed, Thread.State.TIMED_WAITING);
        p("timed park " + LockSupport.getBlocker(timed));
        timed.interrupt();
        timed.join();

        Thread parked = Thread.ofVirtual().start(() -> {
            LockSupport.park();
            p("an interrupt ends a park and the status stays " + Thread.currentThread().isInterrupted());
        });
        await(parked, Thread.State.WAITING);
        parked.interrupt();
        parked.join();

        for (boolean virtual : new boolean[] {true, false}) {
            Runnable sleeps = () -> {
                try {
                    Thread.sleep(10_000);
                    p("slept");
                } catch (InterruptedException e) {
                    p("an interrupt ends a sleep: " + e.getMessage() + ", status "
                            + Thread.currentThread().isInterrupted());
                }
            };
            Thread sleeper = virtual ? Thread.ofVirtual().start(sleeps) : new Thread(sleeps);
            if (!virtual) {
                sleeper.start();
            }
            await(sleeper, Thread.State.TIMED_WAITING);
            LockSupport.unpark(sleeper);
            sleeper.interrupt();
            sleeper.join();
        }

        Thread target = Thread.ofVirtual().start(() -> LockSupport.park());
        Thread joiner = Thread.ofVirtual().start(() -> {
            try {
                target.join();
                p("joined");
            } catch (InterruptedException e) {
                p("an interrupt ends a join, status " + Thread.currentThread().isInterrupted());
            }
        });
        await(joiner, Thread.State.WAITING);
        LockSupport.unpark(joiner);
        joiner.interrupt();
        joiner.join();
        LockSupport.unpark(target);
        target.join();

        Thread ended = Thread.ofVirtual().start(() -> {});
        ended.join();
        Thread later = Thread.ofVirtual().start(() -> {
            LockSupport.parkNanos(20_000_000);
            p("a later thread keeps its own status " + Thread.currentThread().isInterrupted());
        });
        await(later, Thread.State.TIMED_WAITING);
        ended.interrupt();
        LockSupport.unpark(ended);
        p("the ended thread's status " + ended.isInterrupted());
        later.join();

        Thread wa = Thread.ofVirtual().start(() -> {
            synchronized (m) {
                try {
                    m.wait();
                    a = Thread.currentThread().isInterrupted() ? "normal" : "normal without status";
                } catch (InterruptedException e) {
                    a = Thread.currentThread().isInterrupted() ? "IE with status" : "IE";
                }
            }
        });
        await(wa, Thread.State.WAITING);
        Thread wb = Thread.ofVirtual().start(() -> {
            synchronized (m) {
                try {
                    m.wait();
                } catch (InterruptedException e) {
                    p("B interrupted");
                }
            }
        });
        await(wb, Thread.State.WAITING);
        synchronized (m) {
            m.notify();
            wa.interrupt();
        }
        wa.join();
        boolean kept;
        if (a.equals("normal")) {
            kept = wb.getState() == Thread.State.WAITING;
            synchronized (m) {
                m.notifyAll();
            }
        } else {
            kept = a.equals("IE");
        }
        wb.join();
        p("a notify survives an interrupt " + kept);
    }
}
