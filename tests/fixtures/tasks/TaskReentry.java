/**
 * A lock entered again, to depths on both sides of the count a thin lock holds, stays held until
 * its outermost exit. At the deepest level another thread asks for the lock, and it must get it
 * only afterwards. The locks are a fresh object, an object hashed before it is locked, one hashed
 * while it is held, and a synchronized method that calls itself.
 */
public class TaskReentry {
    static final int[] DEPTHS = {1, 2, 3, 126, 127, 128, 129, 300};

    static boolean contended;
    static boolean taken;
    static Thread other;
    static int wrong;

    static void block(Object lock, int depth) {
        synchronized (lock) {
            if (depth > 1) {
                block(lock, depth - 1);
                check(lock);
            } else {
                bottom(lock);
            }
        }
    }

    synchronized void method(int depth) {
        if (depth > 1) {
            method(depth - 1);
            check(this);
        } else {
            bottom(this);
        }
    }

    static void hashedInside(Object lock, int depth) {
        synchronized (lock) {
            if (depth > 1) {
                hashedInside(lock, depth - 1);
                check(lock);
            } else {
                System.identityHashCode(lock);
                bottom(lock);
            }
        }
    }

    static void bottom(Object lock) {
        if (contended) {
            other = Thread.ofVirtual().start(() -> {
                synchronized (lock) {
                    taken = true;
                }
            });
        }
        check(lock);
    }

    /** The lock is still this thread's after letting the other one run. */
    static void check(Object lock) {
        if (contended) {
            Thread.yield();
        }
        if (!Thread.holdsLock(lock) || taken) {
            wrong++;
        }
    }

    /** Joins the other thread, which needs the lock free: one never released is a deadlock. */
    static void report(String kind, int depth, Object lock) throws InterruptedException {
        boolean held = Thread.holdsLock(lock);
        if (contended) {
            other.join();
        }
        System.out.println(kind + " " + depth + (contended ? " contended" : "") + ": wrong "
                + wrong + ", held " + held + ", taken " + taken);
        wrong = 0;
        taken = false;
    }

    public static void main(String[] args) throws InterruptedException {
        for (boolean contend : new boolean[] {false, true}) {
            contended = contend;
            for (int depth : DEPTHS) {
                Object fresh = new Object();
                block(fresh, depth);
                report("object", depth, fresh);

                Object hashed = new Object();
                int hash = System.identityHashCode(hashed);
                block(hashed, depth);
                report("hashed", depth, hashed);
                System.out.println("same hash " + (hash == System.identityHashCode(hashed)));

                Object late = new Object();
                hashedInside(late, depth);
                report("hashed inside", depth, late);

                TaskReentry self = new TaskReentry();
                self.method(depth);
                report("method", depth, self);
            }
        }
    }
}
