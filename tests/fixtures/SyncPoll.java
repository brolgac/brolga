/**
 * A shutdown hook is registered, so compiled code polls for signals, and each mode runs a
 * `synchronized` block. javac ends such a block with a catch-all handler that covers its own
 * `monitorexit`, so an edge enters the handler backward. `MODE` picks what happens in or around
 * the block.
 */
public class SyncPoll {
    static final Object lock = new Object();
    static boolean forever = true;
    static int sink;

    public static void main(String[] args) {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> System.out.println("hook")));
        switch (System.getenv("MODE")) {
            // A call inside the block ends the program.
            case "exit" -> {
                Runnable r = () -> {
                    synchronized (lock) {
                        end(27);
                    }
                };
                r.run();
            }
            // A signal arrives while the block spins.
            case "spin" -> {
                synchronized (lock) {
                    ready();
                    while (forever) {
                        sink++;
                    }
                }
            }
            // A signal arrives while exceptions leave the block again and again.
            case "throwing" -> {
                ready();
                while (forever) {
                    try {
                        synchronized (lock) {
                            fail();
                        }
                    } catch (IllegalStateException expected) {
                        sink++;
                    }
                }
            }
            // A signal arrives while the block calls and returns.
            case "calling" -> {
                ready();
                while (forever) {
                    synchronized (lock) {
                        sink += touch(sink);
                    }
                }
            }
            default -> throw new IllegalArgumentException("mode");
        }
    }

    static void ready() {
        System.out.println("ready");
        System.out.flush();
    }

    static int touch(int value) {
        return value & 1;
    }

    static void fail() {
        throw new IllegalStateException();
    }

    static void end(int status) {
        System.out.println("exiting " + status);
        System.exit(status);
    }
}
