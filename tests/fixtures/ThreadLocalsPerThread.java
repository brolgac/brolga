import java.util.ArrayList;
import java.util.List;

/**
 * Each thread has its own values: a thread that switches away keeps them, a child takes the
 * inheritable ones at construction unless its builder turns that off, and an initialValue that
 * creates and reads many other thread locals grows the values while the outer get runs.
 */
public class ThreadLocalsPerThread {
    static final InheritableThreadLocal<String> inherited = new InheritableThreadLocal<>() {
        @Override
        protected String childValue(String parent) {
            return parent + "+child";
        }

        @Override
        protected String initialValue() {
            return "initial";
        }
    };
    static final ThreadLocal<Integer> number = new ThreadLocal<>();
    static final List<String> lines = new ArrayList<>();

    static synchronized void log(String line) {
        lines.add(line);
    }

    static void run(Thread t) throws InterruptedException {
        t.start();
        t.join();
    }

    public static void main(String[] args) throws Exception {
        Thread beforeAnyValue = new Thread(() -> log("made before any value: " + inherited.get()));
        System.out.println("main " + inherited.get());
        Thread afterInitial = new Thread(() -> log("made after main's initial value: " + inherited.get()));
        inherited.set("v1");
        Thread early = new Thread(() -> log("made at v1: " + inherited.get()));
        inherited.set("v2");
        run(early);
        run(beforeAnyValue);
        run(afterInitial);
        run(Thread.ofPlatform().inheritInheritableThreadLocals(false)
                .unstarted(() -> log("platform without inheritance: " + inherited.get())));
        run(Thread.ofVirtual().unstarted(() -> log("virtual: " + inherited.get())));
        run(Thread.ofVirtual().inheritInheritableThreadLocals(false)
                .unstarted(() -> log("virtual without inheritance: " + inherited.get())));
        Thread grandchild = Thread.ofVirtual().unstarted(() -> {
            Thread inner = new Thread(() -> log("grandchild: " + inherited.get()));
            try {
                run(inner);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        });
        run(grandchild);
        inherited.set(null);
        run(new Thread(() -> log("parent null: " + inherited.get())));
        inherited.remove();
        run(new Thread(() -> log("parent removed: " + inherited.get())));

        Object lock = new Object();
        List<Thread> workers = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            int id = i;
            workers.add(Thread.ofVirtual().start(() -> {
                number.set(id);
                for (int round = 0; round < 3; round++) {
                    Thread.yield();
                    synchronized (lock) {
                        if (number.get() != id) {
                            log("worker " + id + " saw " + number.get());
                        }
                    }
                }
                log("worker " + id + " kept " + number.get());
            }));
        }
        for (Thread w : workers) {
            w.join();
        }
        System.out.println("main's number " + number.get());

        ThreadLocal<?>[] many = new ThreadLocal<?>[100];
        ThreadLocal<String> outer = new ThreadLocal<>() {
            @Override
            protected String initialValue() {
                int sum = 0;
                for (int i = 0; i < many.length; i++) {
                    int value = i;
                    ThreadLocal<Integer> made = ThreadLocal.withInitial(() -> value);
                    many[i] = made;
                    sum += made.get();
                }
                return "sum " + sum;
            }
        };
        run(new Thread(() -> log("outer " + outer.get() + ", again " + outer.get()
                + ", last " + many[99].get())));
        ThreadLocal<String> setsFirst = new ThreadLocal<>() {
            @Override
            protected String initialValue() {
                set("from set");
                return "from initialValue";
            }
        };
        log("initialValue that sets: " + setsFirst.get() + ", then " + setsFirst.get());
        lines.forEach(System.out::println);
    }
}
