// A `synchronized` method takes its lock before the test, and gives it back when the test
// throws. The check of the JVM's version is the first line of the method, as in
// `ArgumentChecks`.

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.NullUnmarked;

@NullMarked
public class ArgumentChecksLocked {
    static final Object OUT = new Object();

    static void say(String text) {
        /*check:text*/ synchronized (OUT) { System.out.println(text); }
    }

    synchronized void use(String name) {
        /*check:name*/ say("use " + name);
    }

    static synchronized void all(String name) {
        /*check:name*/ say("all " + name);
    }

    @NullUnmarked
    static Thread caller(String what, Runnable call) {
        var thread = new Thread(() -> {
            try {
                call.run();
            } catch (NullPointerException e) {
                say(what + " threw " + e.getMessage());
            }
        });
        thread.start();
        return thread;
    }

    @NullUnmarked
    static void run() throws InterruptedException {
        var locked = new ArgumentChecksLocked();
        Thread waiting;
        synchronized (locked) {
            waiting = caller("instance", () -> locked.use(null));
            Thread.sleep(200);
            say("main releases the object");
        }
        waiting.join();
        synchronized (ArgumentChecksLocked.class) {
            waiting = caller("static", () -> all(null));
            Thread.sleep(200);
            say("main releases the class");
        }
        waiting.join();
        // Neither lock is still held.
        caller("again", () -> locked.use("x")).join();
        caller("again", () -> all("y")).join();
    }

    public static void main(String[] args) throws InterruptedException {
        /*check:args*/ run();
    }
}
