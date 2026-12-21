/**
 * What happens to an exception that escapes a thread: its own handler, the default one, the
 * printed report, a handler or a report that throws, a handler set from inside the thread, and
 * main's own handler, which throws. The status stays 1.
 */
public class ThreadHandlers {
    static class Unprintable extends RuntimeException {
        @Override
        public String getMessage() {
            throw new IllegalStateException("no message");
        }
    }

    static void run(Thread t) throws InterruptedException {
        t.start();
        t.join();
    }

    public static void main(String[] args) throws Exception {
        run(new Thread(() -> {
            throw new IllegalStateException("printed");
        }, "plain"));
        Thread own = new Thread(() -> {
            throw new IllegalStateException("own");
        });
        own.setUncaughtExceptionHandler((t, e) -> System.out.println("own handler: " + t.getName()
                + " " + e.getMessage() + ", current " + (Thread.currentThread() == t) + ", "
                + t.getState() + " " + t.isAlive()));
        run(own);
        System.out.println("handler after the end " + own.getUncaughtExceptionHandler());
        run(Thread.ofVirtual().name("vh").uncaughtExceptionHandler((t, e) -> System.out.println(
                "builder handler: " + t.getName() + " " + e.getMessage())).unstarted(() -> {
                    throw new IllegalStateException("virtual");
                }));
        run(Thread.ofVirtual().unstarted(() -> {
            throw new IllegalStateException("unnamed virtual");
        }));
        run(new Thread(() -> {
            Thread.currentThread().setUncaughtExceptionHandler((t, e) -> System.out.println(
                    "set from inside: " + e.getMessage()));
            throw new IllegalStateException("inside");
        }));
        Thread throwing = new Thread(() -> {
            throw new IllegalStateException("first");
        }, "throwing");
        throwing.setUncaughtExceptionHandler((t, e) -> {
            throw new IllegalArgumentException("from the handler");
        });
        run(throwing);
        run(new Thread(() -> {
            throw new Unprintable();
        }, "unprintable"));

        Thread.setDefaultUncaughtExceptionHandler((t, e) -> System.out.println("default: "
                + t.getName() + " " + e.getMessage()));
        run(new Thread(() -> {
            throw new IllegalStateException("to the default");
        }, "defaulted"));
        Thread preferred = new Thread(() -> {
            throw new IllegalStateException("own first");
        });
        preferred.setUncaughtExceptionHandler((t, e) -> System.out.println("own before default: "
                + e.getMessage()));
        run(preferred);
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            throw new IllegalStateException("default fails");
        });
        run(new Thread(() -> {
            throw new IllegalStateException("x");
        }, "default throws"));
        Thread.setDefaultUncaughtExceptionHandler(null);

        Thread.currentThread().setName("renamed main");
        Thread.currentThread().setUncaughtExceptionHandler((t, e) -> {
            System.out.println("main's handler: " + t.getName() + " " + e.getMessage() + ", "
                    + t.getState());
            throw new IllegalStateException("main's handler fails");
        });
        throw new IllegalStateException("from main");
    }
}
