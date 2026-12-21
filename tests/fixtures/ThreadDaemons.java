/** Whether a new thread is a daemon: inherited from the thread that makes it, unless set. */
public class ThreadDaemons {
    static void show(String what, Thread t) {
        System.out.println(what + " daemon=" + t.isDaemon());
    }

    public static void main(String[] args) throws Exception {
        show("from main", new Thread(() -> { }));
        Thread d = new Thread(() -> {
            show("from daemon", new Thread(() -> { }));
            Thread o = new Thread(() -> { });
            o.setDaemon(false);
            show("from daemon, set false", o);
            show("builder from daemon", Thread.ofPlatform().unstarted(() -> { }));
            show("builder daemon(false) from daemon",
                    Thread.ofPlatform().daemon(false).unstarted(() -> { }));
        });
        d.setDaemon(true);
        d.start();
        d.join();
        Thread v = Thread.ofVirtual().start(() -> {
            show("from virtual", new Thread(() -> { }));
            show("builder from virtual", Thread.ofPlatform().unstarted(() -> { }));
        });
        v.join();
        show("virtual", v);
        try {
            Thread.ofVirtual().unstarted(() -> { }).setDaemon(false);
        } catch (IllegalArgumentException e) {
            System.out.println("virtual setDaemon(false): " + e.getMessage());
        }
        Thread.ofVirtual().unstarted(() -> { }).setDaemon(true);
        System.out.println("virtual setDaemon(true) ok");
        Thread r = new Thread(() -> {
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                System.out.println("interrupted");
            }
        });
        r.start();
        try {
            r.setDaemon(true);
        } catch (IllegalThreadStateException e) {
            System.out.println("alive setDaemon: " + e.getMessage());
        }
        r.join();
        r.setDaemon(true);
        System.out.println("ended setDaemon ok, daemon=" + r.isDaemon());
    }
}
