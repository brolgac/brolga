import java.util.concurrent.locks.LockSupport;

/**
 * Loads of a field and an array element that another thread writes are not reused across
 * {@code Thread.start}, {@code join}, {@code sleep} and {@code LockSupport.park}, and a store
 * made before {@code start} is what the new thread reads. A driver virtual thread runs every
 * case, so on the JVM's one carrier a started thread runs only when the driver blocks, as it
 * does here, and every value the driver reads is fixed.
 */
public class ThreadLoads {
    int plain;
    final int[] cells = new int[1];

    static String acrossStart(ThreadLoads t) throws InterruptedException {
        t.plain = 1;
        t.cells[0] = 1;
        int[] seen = new int[2];
        Thread reader = Thread.ofVirtual().unstarted(() -> {
            seen[0] = t.plain;
            seen[1] = t.cells[0];
            t.plain = 2;
            t.cells[0] = 2;
        });
        String before = reader.getState() + " " + reader.isAlive();
        reader.start();
        String after = reader.getState() + " " + reader.isAlive();
        reader.join();
        return before + " / " + after + " / saw " + seen[0] + " " + seen[1]
                + " / now " + t.plain + " " + t.cells[0];
    }

    static String acrossJoin(ThreadLoads t, boolean platform) throws InterruptedException {
        int a = t.plain;
        int b = t.cells[0];
        int v = platform ? 4 : 3;
        Runnable body = () -> {
            t.plain = v;
            t.cells[0] = v;
        };
        Thread w = platform ? Thread.ofPlatform().start(body) : Thread.ofVirtual().start(body);
        w.join();
        return a + " " + b + " -> " + t.plain + " " + t.cells[0];
    }

    static String acrossSleep(ThreadLoads t) throws InterruptedException {
        Thread w = Thread.ofVirtual().unstarted(() -> {
            t.plain = 5;
            t.cells[0] = 5;
        });
        int a = t.plain;
        int b = t.cells[0];
        w.start();
        Thread.sleep(20);
        String result = a + " " + b + " -> " + t.plain + " " + t.cells[0];
        w.join();
        return result;
    }

    static String acrossPark(ThreadLoads t) throws InterruptedException {
        Thread me = Thread.currentThread();

        // On the JVM an earlier join can leave a permit behind; this takes it.
        LockSupport.parkNanos(1);
        int a = t.plain;
        int b = t.cells[0];
        Thread w = Thread.ofVirtual().start(() -> {
            t.plain = 6;
            t.cells[0] = 6;
            LockSupport.unpark(me);
        });
        LockSupport.park();
        String result = a + " " + b + " -> " + t.plain + " " + t.cells[0];
        w.join();
        return result;
    }

    /** A loop whose exit test reads the field and the element, with a park in its body. */
    static int untilWritten(ThreadLoads t) throws InterruptedException {
        Thread me = Thread.currentThread();
        Thread w = Thread.ofVirtual().start(() -> {
            t.plain = 7;
            LockSupport.unpark(me);
            LockSupport.parkNanos(1_000_000);
            t.cells[0] = 7;
            LockSupport.unpark(me);
        });
        while (t.plain != 7 || t.cells[0] != 7) {
            LockSupport.park();
        }
        w.join();
        return t.plain + t.cells[0];
    }

    public static void main(String[] args) throws Exception {
        ThreadLoads t = new ThreadLoads();
        Thread driver = Thread.ofVirtual().start(() -> {
            try {
                System.out.println("start: " + acrossStart(t));
                System.out.println("join: " + acrossJoin(t, false));
                System.out.println("platform join: " + acrossJoin(t, true));
                System.out.println("sleep: " + acrossSleep(t));
                System.out.println("park: " + acrossPark(t));
                System.out.println("loop: " + untilWritten(t));
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        });
        driver.join();
    }
}
