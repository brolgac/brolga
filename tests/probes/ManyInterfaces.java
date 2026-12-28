import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * For a machine with several network interfaces. Run it on the JVM and compiled, and compare:
 *
 * <pre>
 *   javac -d out ManyInterfaces.java
 *   java -cp out ManyInterfaces [host...] > jvm.txt
 *   brolgac out --main=ManyInterfaces -o many
 *   ./many [host...] > here.txt
 *   diff jvm.txt here.txt
 * </pre>
 *
 * <p>Lists are printed in the order they come in. A host named on the command line is tested with
 * {@code isReachable} from any interface and from each one; name the router and a host that does
 * not answer. A temporary IPv6 address can change between the two runs.
 *
 * <p>Say more with an alias, which needs root and is undone by the second command:
 * {@code ip addr add 192.0.2.10/32 dev eth0 label eth0:1} and {@code ip addr del 192.0.2.10/32
 * dev eth0}. A second address without {@code brd} on an interface, a tunnel and an interface that
 * is down with an address each add a case.
 *
 * <p>The JVM run as root sends ICMP where the compiled program connects to TCP port 7, so run
 * both as an ordinary user.
 */
public class ManyInterfaces {
    interface Call {
        Object get() throws Exception;
    }

    static boolean ordered;

    static void show(String label, Call call) {
        try {
            Object result = call.get();
            if (result instanceof byte[] bytes) {
                result = Arrays.toString(bytes);
            }
            System.out.println(label + " = " + result);
        } catch (Exception thrown) {
            System.out.println(label + " ! " + thrown);
        }
    }

    static <T> List<T> arrange(List<T> list) {
        List<T> copy = new ArrayList<>(list);
        if (!ordered) {
            copy.sort(Comparator.comparing(String::valueOf));
        }
        return copy;
    }

    static String scoped(Inet6Address six) {
        return six + " id " + six.getScopeId() + " of " + six.getScopedInterface();
    }

    static void describe(NetworkInterface found, String indent) throws Exception {
        System.out.println(indent + found + " " + found.getName() + "|" + found.getDisplayName()
                + " index " + found.getIndex() + " virtual " + found.isVirtual() + " parent "
                + found.getParent() + " hash " + (found.hashCode() == found.getName().hashCode()));
        show(indent + " up", found::isUp);
        show(indent + " loopback", found::isLoopback);
        show(indent + " pointToPoint", found::isPointToPoint);
        show(indent + " multicast", found::supportsMulticast);
        show(indent + " mtu", found::getMTU);
        show(indent + " hardware", found::getHardwareAddress);
        show(indent + " addresses", () -> arrange(Collections.list(found.getInetAddresses())));
        show(indent + " stream", () -> arrange(found.inetAddresses().toList()));
        show(indent + " characteristics", () -> Integer.toHexString(
                found.inetAddresses().spliterator().characteristics()) + " "
                + Integer.toHexString(found.subInterfaces().spliterator().characteristics()));
        for (InetAddress address : arrange(Collections.list(found.getInetAddresses()))) {
            if (address instanceof Inet6Address six) {
                System.out.println(indent + " scoped " + scoped(six));
            }
        }
        for (InterfaceAddress bound : arrange(found.getInterfaceAddresses())) {
            int broadcast = bound.getBroadcast() == null ? 0 : bound.getBroadcast().hashCode();
            System.out.println(indent + " bound " + bound + " " + bound.getNetworkPrefixLength()
                    + " " + (bound.hashCode() == bound.getAddress().hashCode() + broadcast
                            + bound.getNetworkPrefixLength())
                    + " " + bound.equals(bound) + " " + bound.equals(null));
        }
        for (NetworkInterface child : arrange(Collections.list(found.getSubInterfaces()))) {
            describe(child, indent + "  sub ");
            show(indent + "  byName", () -> {
                NetworkInterface named = NetworkInterface.getByName(child.getName());
                return named + " " + named.equals(child) + " " + named.equals(found) + " "
                        + named.getParent();
            });
        }
        show(indent + " subStream", () -> arrange(found.subInterfaces().toList()));
    }

    static void lookups(NetworkInterface found) {
        String name = found.getName();
        show("byName " + name, () -> NetworkInterface.getByName(name).equals(found));
        show("byIndex " + name, () -> NetworkInterface.getByIndex(found.getIndex()));
        show("byName " + name + ":99", () -> NetworkInterface.getByName(name + ":99"));
        show("equals " + name, () -> found.equals(found) + " " + found.equals(null) + " "
                + found.equals(name));
        for (InetAddress address : arrange(found.inetAddresses().toList())) {
            show("byAddress " + address, () -> NetworkInterface.getByInetAddress(address));
            show("byBytes " + address, () -> NetworkInterface.getByInetAddress(
                    InetAddress.getByAddress(address.getAddress())));
        }
        for (String text : new String[] {"fe80::9", "fec0::9", "2001:db8::9", "::1", "ff02::1"}) {
            show("literal " + text + "%" + name, () -> scoped(
                    (Inet6Address) InetAddress.getByName(text + "%" + name)));
            show("ofInterface " + text + " " + name, () -> scoped(Inet6Address.getByAddress(
                    "h", InetAddress.getByName(text).getAddress(), found)));
        }
    }

    public static void main(String[] args) throws Exception {
        ordered = true;
        List<NetworkInterface> all =
                arrange(Collections.list(NetworkInterface.getNetworkInterfaces()));
        for (NetworkInterface found : all) {
            describe(found, "");
        }
        show("stream", () -> arrange(NetworkInterface.networkInterfaces().toList()));
        show("streamCharacteristics", () -> Integer.toHexString(
                NetworkInterface.networkInterfaces().spliterator().characteristics()));
        show("exhausted", () -> {
            var enumeration = NetworkInterface.getNetworkInterfaces();
            Collections.list(enumeration);
            return enumeration.nextElement();
        });
        show("list", () -> {
            all.get(0).getInterfaceAddresses().add(null);
            return "changed";
        });
        all.forEach(ManyInterfaces::lookups);

        show("byName null", () -> NetworkInterface.getByName(null));
        for (String name : new String[] {"", "none0", "x".repeat(100), "lo\0x", "LO", "lo:"}) {
            show("byName [" + name + "]", () -> NetworkInterface.getByName(name));
        }
        for (int index : new int[] {0, -1, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            show("byIndex " + index, () -> NetworkInterface.getByIndex(index));
        }
        show("byAddress null", () -> NetworkInterface.getByInetAddress(null));
        for (String text : new String[] {
                "127.0.0.2", "0.0.0.0", "::", "192.0.2.1", "::1%99999", "fe80::1"}) {
            show("byAddress " + text,
                    () -> NetworkInterface.getByInetAddress(InetAddress.getByName(text)));
        }
        show("literal no interface", () -> InetAddress.getByName("fe80::1%none0"));

        byte[] one = InetAddress.getByName("::1").getAddress();
        byte[] mapped = InetAddress.getByName("::1").getAddress();
        mapped[10] = -1;
        mapped[11] = -1;
        for (int scope : new int[] {0, 5, -1, -7, Integer.MAX_VALUE}) {
            show("scope " + scope, () -> scoped(Inet6Address.getByAddress("h", one, scope)));
        }
        for (byte[] bytes : new byte[][] {mapped, new byte[4], null}) {
            show("scope of bytes", () -> Inet6Address.getByAddress("h", bytes, 3));
            show("interface of bytes",
                    () -> Inet6Address.getByAddress("h", bytes, (NetworkInterface) null));
        }
        show("no interface", () -> scoped(
                Inet6Address.getByAddress(null, one, (NetworkInterface) null)));
        show("unscoped", () -> ((Inet6Address) InetAddress.getByName("::1"))
                .getScopedInterface());

        for (String host : args) {
            InetAddress to = InetAddress.getByName(host);
            reach("any " + host, to, null);
            for (NetworkInterface from : all) {
                reach(from.getName() + " " + host, to, from);
            }
        }
        // Each interface's own addresses, from itself.
        for (NetworkInterface from : all) {
            for (InetAddress own : Collections.list(from.getInetAddresses())) {
                reach(from.getName() + " own " + own, own, from);
                reach("any own " + own, own, null);
            }
        }
    }

    static void reach(String label, InetAddress to, NetworkInterface from) {
        long start = System.nanoTime();
        show("reach " + label, () -> {
            boolean answered = to.isReachable(from, 0, 2000);
            boolean waited = System.nanoTime() - start > 1_000_000_000L;
            return answered + (waited ? " after a wait" : "");
        });
    }
}
