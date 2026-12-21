/**
 * A new thread takes the inheritable values while {@code Thread}'s constructor runs, so a
 * subclass's constructor body runs after {@code childValue} and cannot change what the thread
 * took. A {@code childValue} that throws leaves the constructor or the builder.
 *
 * <p>The virtual threads come last and quietly: the JVM starts threads of its own with the first
 * one, and they inherit too.
 */
public class ThreadLocalsSubclass {
    static boolean quiet;
    static final InheritableThreadLocal<String> VALUE = new InheritableThreadLocal<>() {
        @Override
        protected String childValue(String parent) {
            if (!quiet) {
                System.out.println("childValue of " + parent);
            }
            if (parent.equals("refused")) {
                throw new IllegalStateException("refused");
            }
            return parent + "+child";
        }
    };

    static class Reads extends Thread {
        Reads(String next) {
            System.out.println("constructor body sees " + VALUE.get());
            VALUE.set(next);
        }

        Reads(String next, String name) {
            super(name);
            System.out.println("named constructor body sees " + VALUE.get());
            VALUE.set(next);
        }

        @Override
        public void run() {
            System.out.println(getName() + " runs with " + VALUE.get());
        }
    }

    static void report() {
        System.out.println(Thread.currentThread().getName() + " runs with " + VALUE.get());
    }

    static void run(Thread thread) throws InterruptedException {
        thread.start();
        thread.join();
    }

    public static void main(String[] args) throws InterruptedException {
        VALUE.set("one");
        Thread unnamed = new Reads("two");
        Thread named = new Reads("three", "named");
        run(unnamed);
        run(named);

        run(Thread.ofPlatform().name("built").unstarted(ThreadLocalsSubclass::report));

        VALUE.set("refused");
        try {
            new Reads("never");
        } catch (IllegalStateException e) {
            System.out.println("constructor threw " + e.getMessage());
        }
        try {
            Thread.ofPlatform().unstarted(ThreadLocalsSubclass::report);
        } catch (IllegalStateException e) {
            System.out.println("builder threw " + e.getMessage());
        }
        System.out.println("main has " + VALUE.get());
        VALUE.remove();
        run(new Thread(ThreadLocalsSubclass::report));

        quiet = true;
        VALUE.set("virtual");
        Thread.ofVirtual().name("started").start(ThreadLocalsSubclass::report).join();
        Thread.startVirtualThread(ThreadLocalsSubclass::report).join();
    }
}
