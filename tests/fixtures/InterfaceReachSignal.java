import java.net.InetAddress;

/**
 * A stop signal during {@code isReachable} where nothing answers, which `stalled_echo.c` arranges.
 * The argument says where the call is made and whether there is a hook.
 */
public class InterfaceReachSignal {
    static void reach() {
        try {
            System.out.println("ready");
            boolean answered = InetAddress.getByName("127.0.0.1").isReachable(600_000);
            System.out.println("returned " + answered);
        } catch (Exception thrown) {
            System.out.println("threw " + thrown);
        }
    }

    public static void main(String[] args) throws Exception {
        if (!args[0].equals("noHook")) {
            Runtime.getRuntime()
                    .addShutdownHook(new Thread(() -> System.out.println("hook")));
        }
        if (args[0].equals("inThread")) {
            Thread waiter = Thread.ofVirtual().start(InterfaceReachSignal::reach);
            waiter.join();
        } else {
            reach();
        }
    }
}
