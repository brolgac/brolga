/**
 * A program that starts no task but waits on a monitor and asks who holds it. Reaching
 * {@code wait} makes it run its code as a task, so both behave as on the JVM. A wait whose
 * thread is already interrupted throws at once, after the ownership and argument checks, and
 * clears the status; the two checks keep it. A null receiver throws before any argument check.
 */
public class WaitWithoutTasks {
    interface Body {
        void run() throws Exception;
    }

    static void onNull(String what, Body body) {
        try {
            body.run();
            System.out.println(what + ": ok");
        } catch (Exception e) {
            System.out.println(what + ": " + e.getClass().getSimpleName());
        }
    }

    public static void main(String[] args) throws InterruptedException {
        Object o = new Object();
        System.out.println("holds before " + Thread.holdsLock(o));
        synchronized (o) {
            o.wait(10);
            System.out.println("holds inside " + Thread.holdsLock(o));
        }
        try {
            o.notify();
        } catch (IllegalMonitorStateException e) {
            System.out.println(e);
        }
        Thread.currentThread().interrupt();
        try {
            o.wait();
        } catch (IllegalMonitorStateException e) {
            System.out.println("unowned first: " + e + ", still interrupted "
                    + Thread.currentThread().isInterrupted());
        }
        synchronized (o) {
            try {
                o.wait(-1);
            } catch (IllegalArgumentException e) {
                System.out.println("negative first: " + e + ", still interrupted "
                        + Thread.currentThread().isInterrupted());
            }
        }
        synchronized (o) {
            try {
                o.wait();
                System.out.println("waited");
            } catch (InterruptedException e) {
                System.out.println("interrupted at once: " + e + ", status cleared "
                        + !Thread.currentThread().isInterrupted());
            }
        }
        Object none = null;
        onNull("wait(-1) on null", () -> none.wait(-1));
        onNull("wait(0, 1000000) on null", () -> none.wait(0, 1_000_000));
        onNull("notify on null", () -> none.notify());
        onNull("notifyAll on null", () -> none.notifyAll());
    }
}
