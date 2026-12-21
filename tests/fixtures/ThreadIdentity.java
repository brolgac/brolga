import java.time.Duration;
import java.util.concurrent.ThreadFactory;

/** Names, states, flags and argument checks of threads, with every thread joined before main prints. */
public class ThreadIdentity {
    static final Object lock = new Object();
    static boolean released;

    static void p(String s) {
        System.out.println(s);
    }

    static String masked(Thread t) {
        return t.toString().replaceAll("#\\d+", "#N");
    }

    interface Action {
        void run() throws Exception;
    }

    static void t(String what, Action a) {
        try {
            a.run();
            p(what + ": ok");
        } catch (Throwable e) {
            p(what + ": " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    public static void main(String[] args) throws Exception {
        Thread main = Thread.currentThread();
        p("main " + main.getName() + " " + main.getPriority() + " " + main.isDaemon() + " "
                + main.isVirtual() + " " + main.getState() + " " + masked(main));
        p("context loader " + (main.getContextClassLoader() != null));
        p("own stack " + (main.getStackTrace().length > 0));

        Thread a = new Thread();
        Thread b = new Thread(() -> p("b runs as " + Thread.currentThread().getName()));
        Thread named = new Thread("named");
        Thread c = Thread.ofPlatform().unstarted(() -> {});
        p("names " + a.getName() + " " + b.getName() + " " + named.getName() + " " + c.getName());
        ThreadFactory f = Thread.ofPlatform().name("w-", 5).factory();
        p("factory " + f.newThread(() -> {}).getName() + " " + f.newThread(() -> {}).getName());
        Thread v = Thread.ofVirtual().unstarted(() -> {});
        p("virtual [" + v.getName() + "] " + v.isVirtual() + " " + v.isDaemon() + " " + masked(v));
        Thread vn = Thread.ofVirtual().name("vn").unstarted(() -> {});
        p("virtual named " + masked(vn));
        p("new " + a.getState() + " " + a.isAlive() + " " + masked(a));

        b.start();
        b.join();
        p("ended " + b.getState() + " " + b.isAlive() + " " + masked(b));
        t("start again", b::start);
        t("virtual start again", () -> {
            Thread s = Thread.startVirtualThread(() -> {});
            s.join();
            s.start();
        });
        t("setDaemon after end", () -> b.setDaemon(true));
        vn.start();
        vn.join();
        p("virtual ended " + masked(vn));

        Thread held = new Thread(() -> {
            synchronized (lock) {
                while (!released) {
                    try {
                        lock.wait();
                    } catch (InterruptedException e) {
                        p("held interrupted");
                    }
                }
            }
        });
        held.start();
        t("setDaemon while alive", () -> held.setDaemon(true));
        t("start while alive", held::start);
        synchronized (lock) {
            released = true;
            lock.notifyAll();
        }
        held.join();

        Thread d = new Thread(() -> {
            Thread child = new Thread(() -> {});
            Thread platformChild = Thread.ofPlatform().daemon(false).unstarted(() -> {});
            p("daemon child " + child.isDaemon() + " " + platformChild.isDaemon());
        });
        d.setDaemon(true);
        d.start();
        d.join();
        Thread.ofVirtual().start(() -> p("platform made in virtual is daemon "
                + new Thread(() -> {}).isDaemon() + ", builder default "
                + Thread.ofPlatform().unstarted(() -> {}).isDaemon())).join();

        Thread pr = new Thread(() -> {});
        pr.setPriority(Thread.MAX_PRIORITY);
        p("priority " + pr.getPriority() + " " + masked(pr));
        t("priority 0", () -> pr.setPriority(0));
        t("priority 11", () -> pr.setPriority(11));
        v.setPriority(7);
        p("virtual priority " + v.getPriority());
        p("builder priority " + Thread.ofPlatform().priority(7).unstarted(() -> {}).getPriority());
        t("virtual setDaemon(false)", () -> v.setDaemon(false));

        t("null name", () -> new Thread(() -> {}, null));
        t("setName null", () -> a.setName(null));
        t("builder name null", () -> Thread.ofPlatform().name(null));
        t("negative start", () -> Thread.ofVirtual().name("x", -1));
        t("startVirtualThread null", () -> Thread.startVirtualThread(null));
        t("unstarted null", () -> Thread.ofPlatform().unstarted(null));
        t("stackSize -1", () -> Thread.ofPlatform().stackSize(-1));
        t("null task runs nothing", () -> {
            Thread n = new Thread((Runnable) null);
            n.start();
            n.join();
        });
        a.setName("renamed");
        p("renamed " + a.getName());

        Thread pre = new Thread(() -> p("interrupted at start " + Thread.currentThread().isInterrupted()));
        pre.interrupt();
        p("before start " + pre.isInterrupted());
        pre.start();
        pre.join();
        p("after end " + pre.isInterrupted());

        t("sleep -1", () -> Thread.sleep(-1));
        t("sleep nanos", () -> Thread.sleep(0, 1_000_000));
        t("sleep zero duration", () -> Thread.sleep(Duration.ZERO));
        t("sleep negative duration", () -> Thread.sleep(Duration.ofMillis(-1)));
        main.interrupt();
        t("interrupted sleep(0)", () -> Thread.sleep(0));
        p("status after " + Thread.interrupted());
        main.interrupt();
        t("interrupted sleep(-duration)", () -> Thread.sleep(Duration.ofMillis(-1)));
        p("status after " + Thread.interrupted());
        t("join -1", () -> b.join(-1));
        t("join nanos", () -> b.join(0, -1));
        t("join(Duration) unstarted", () -> a.join(Duration.ofMillis(1)));
        t("join() unstarted", () -> a.join());
        p("join(Duration) ended " + b.join(Duration.ofMillis(1)));
        main.interrupt();
        t("interrupted join of ended", () -> b.join());
        p("status after " + Thread.interrupted());
        t("self join(5)", () -> main.join(5));
        p("self join(Duration) " + main.join(Duration.ofMillis(5)));

        Thread failing = new Thread(() -> {
            throw new IllegalStateException("boom");
        }, "failing");
        failing.start();
        failing.join();
        Thread handled = new Thread(() -> {
            throw new IllegalStateException("handled");
        });
        handled.setUncaughtExceptionHandler((t, e) -> p("handler " + t.getName() + " " + e.getMessage()));
        handled.start();
        handled.join();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> p("default " + t.getName() + " " + e.getMessage()));
        Thread byDefault = Thread.ofVirtual().name("vd").start(() -> {
            throw new IllegalStateException("default");
        });
        byDefault.join();
        Thread throwingHandler = new Thread(() -> {
            throw new IllegalStateException("first");
        });
        throwingHandler.setUncaughtExceptionHandler((t, e) -> {
            throw new IllegalStateException("from handler");
        });
        throwingHandler.start();
        throwingHandler.join();
        p("done");
    }
}
