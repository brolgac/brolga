import java.net.ConnectException;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** {@code InetAddress.isReachable} with addresses that any machine answers for alike. */
public class InterfaceReach {
    interface Call {
        Object get() throws Exception;
    }

    static void show(String label, Call call) {
        try {
            System.out.println(label + " = " + call.get());
        } catch (ConnectException thrown) {
            // OpenJDK throws on macOS where it answers false on Linux.
            boolean noRoute = thrown.getMessage().startsWith("No route to host");
            System.out.println(label + (noRoute ? " = false" : " ! " + thrown));
        } catch (Exception thrown) {
            System.out.println(label + " ! " + thrown);
        }
    }

    public static void main(String[] args) throws Exception {
        InetAddress four = InetAddress.getByName("127.0.0.1");
        show("timeout", () -> four.isReachable(-1));
        show("ttl", () -> four.isReachable(null, -1, 10));
        show("both", () -> four.isReachable(null, -1, -1));
        show("timeout of three", () -> four.isReachable(null, 0, -1));
        for (int ttl : new int[] {1, 255, 256, 100000}) {
            show("ttl " + ttl, () -> four.isReachable(null, ttl, 500));
            show("ttl " + ttl + " ::1",
                    () -> InetAddress.getByName("::1").isReachable(null, ttl, 500));
        }
        for (String text : new String[] {
                "127.0.0.1", "127.0.0.2", "::1", "0.0.0.0", "::", "192.0.2.1", "2001:db8::1",
                "255.255.255.255", "224.0.0.1", "ff02::1", "fe80::1", "::1%7"}) {
            InetAddress to = InetAddress.getByName(text);
            if (System.getenv("REACH_WITH_TIME") == null) {
                show(text + " 0", () -> to.isReachable(0));
            }
            show(text + " 200", () -> to.isReachable(200));
        }
        List<NetworkInterface> all =
                Collections.list(NetworkInterface.getNetworkInterfaces());
        all.sort(Comparator.comparing(NetworkInterface::getName));
        for (NetworkInterface from : all) {
            for (String text : new String[] {"127.0.0.1", "::1", "192.0.2.1"}) {
                show(from.getName() + " " + text,
                        () -> InetAddress.getByName(text).isReachable(from, 5, 200));
            }
        }
    }
}
