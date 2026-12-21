/**
 * A task holds a lock while it is suspended and main collects and refills the heap. In
 * {@code parked} the task yields inside its block, so the lock stays thin and is counted in the
 * suspended task's saved count. In {@code wait} the task waits with a timeout, so the lock is
 * inflated and released, and the task takes it back afterwards; an array it references keeps
 * its contents.
 */
public class HeldWhileSuspended {
    static volatile boolean held;
    static volatile boolean collected;

    public static void main(String[] args) {
        if (args[0].equals("parked")) {
            Tasks.start(HeldWhileSuspended::parked);
        } else {
            Tasks.start(HeldWhileSuspended::waits);
        }
        while (!held) {
            Tasks.yieldNow();
        }
        System.gc();
        int[][] filler = new int[200][];
        for (int i = 0; i < filler.length; i++) {
            filler[i] = new int[256];
        }
        collected = true;
        while (Tasks.live() > 0) {
            Tasks.yieldNow();
        }
    }

    static void parked() {
        Object lock = new Object();
        synchronized (lock) {
            held = true;
            while (!collected) {
                Tasks.yieldNow();
            }
            System.out.println("parked " + Thread.holdsLock(lock));
        }
    }

    static void waits() {
        Object lock = new Object();
        int[] child = new int[256];
        child[0] = 73;
        synchronized (lock) {
            held = true;
            try {
                lock.wait(30);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            System.out.println("wait " + Thread.holdsLock(lock) + " " + child[0]);
        }
    }
}
