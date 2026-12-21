/**
 * Each shutdown hook runs on its own thread, so hooks can wait for each other. A hook that was
 * started before the shutdown does not run again, a live thread cannot be registered, a virtual
 * thread can, and the process ends when the hooks end even though one started a non-daemon thread.
 * A monitor and a turn counter fix the order of the output.
 */
public class ShutdownHookThreads {
    private static final Object TURNS = new Object();
    private static int turn;

    static void await(int mine) {
        synchronized (TURNS) {
            while (turn != mine) {
                try {
                    TURNS.wait();
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            }
        }
    }

    static void pass() {
        synchronized (TURNS) {
            turn++;
            TURNS.notifyAll();
        }
    }

    static void describe() {
        Thread me = Thread.currentThread();
        System.out.println("hook " + me.getName() + " virtual=" + me.isVirtual() + " daemon="
                + me.isDaemon() + " state=" + me.getState());
    }

    public static void main(String[] args) throws Exception {
        Runtime rt = Runtime.getRuntime();
        Object gate = new Object();
        Thread alive = new Thread(() -> {
            synchronized (gate) {
                try {
                    gate.wait();
                } catch (InterruptedException e) {
                    System.out.println("never");
                }
            }
        });
        alive.setDaemon(true);
        alive.start();
        try {
            rt.addShutdownHook(alive);
        } catch (IllegalArgumentException e) {
            System.out.println("alive: " + e.getMessage());
        }
        Thread ended = new Thread(() -> System.out.println("ended ran"), "ended");
        ended.start();
        ended.join();
        rt.addShutdownHook(ended);
        Thread early = new Thread(() -> System.out.println("early ran"), "early");
        rt.addShutdownHook(early);
        early.start();
        early.join();

        rt.addShutdownHook(new Thread(() -> {
            await(1);
            describe();
            System.out.println("A saw B");
            pass();
        }, "A"));
        rt.addShutdownHook(new Thread(() -> {
            describe();
            pass();
        }, "B"));
        rt.addShutdownHook(Thread.ofVirtual().name("V").unstarted(() -> {
            await(2);
            describe();
            pass();
        }));
        rt.addShutdownHook(new Thread(() -> {
            await(3);
            Thread lingering = new Thread(() -> {
                try {
                    Thread.sleep(60_000);
                    System.out.println("never");
                } catch (InterruptedException e) {
                    System.out.println("never");
                }
            });
            System.out.println("C starts a non-daemon, daemon=" + lingering.isDaemon());
            lingering.start();
            System.out.println("C ends");
        }, "C"));
        System.out.println("main returns");
    }
}
