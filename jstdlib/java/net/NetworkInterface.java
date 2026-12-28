package java.net;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import brolga.internal.NativeFiles;
import brolga.internal.NativeInterfaces;

/**
 * A network interface with the addresses it had when it was looked up. What a method with a
 * {@code throws} clause answers is read again at each call.
 *
 * <p>As on the JVM on Linux (fixture `NetworkInterfaces`): only an interface with an address is listed, an
 * address named for an alias such as {@code eth0:1} belongs to {@code eth0} and to a
 * subinterface of it, and each list is in the reverse of the order in which the system gives it,
 * IPv4 before IPv6. With {@code java.net.preferIPv4Stack} there are no IPv6 addresses.
 */
public final class NetworkInterface {
    private final String name;
    private final int index;
    private final InterfaceAddress[] bindings;
    private final NetworkInterface[] children;

    /** Set on a subinterface that was reached through its parent, not on one found by name. */
    private NetworkInterface parent;

    private NetworkInterface(
            String name, int index, InterfaceAddress[] bindings, NetworkInterface[] children) {
        this.name = name;
        this.index = index;
        this.bindings = bindings;
        this.children = children;
    }

    public String getName() {
        return name;
    }

    public String getDisplayName() {
        return name;
    }

    public int getIndex() {
        return index;
    }

    InetAddress[] addresses() {
        InetAddress[] addresses = new InetAddress[bindings.length];
        for (int i = 0; i < bindings.length; i++) {
            addresses[i] = bindings[i].getAddress();
        }
        return addresses;
    }

    public Enumeration<InetAddress> getInetAddresses() {
        return Collections.enumeration(Arrays.asList(addresses()));
    }

    public Stream<InetAddress> inetAddresses() {
        InetAddress[] addresses = addresses();
        // The system may list one address twice.
        boolean distinct = new HashSet<>(Arrays.asList(addresses)).size() == addresses.length;
        return stream(addresses, distinct ? Spliterator.DISTINCT : 0);
    }

    public List<InterfaceAddress> getInterfaceAddresses() {
        return List.of(bindings);
    }

    public Enumeration<NetworkInterface> getSubInterfaces() {
        return Collections.enumeration(Arrays.asList(children));
    }

    public Stream<NetworkInterface> subInterfaces() {
        return stream(children, Spliterator.DISTINCT);
    }

    private static <T> Stream<T> stream(T[] elements, int characteristics) {
        return StreamSupport.stream(Spliterators.spliterator((Object[]) elements,
                characteristics | Spliterator.NONNULL | Spliterator.IMMUTABLE), false);
    }

    public boolean isVirtual() {
        return name.indexOf(':') >= 0;
    }

    /** Null also for a subinterface that was looked up by its name, as on the JVM. */
    public NetworkInterface getParent() {
        return parent;
    }

    public static NetworkInterface getByName(String name) throws SocketException {
        Objects.requireNonNull(name);
        for (NetworkInterface found : list()) {
            if (found.name.equals(name)) {
                return found;
            }
            for (NetworkInterface child : found.children) {
                if (child.name.equals(name)) {
                    return new NetworkInterface(
                            child.name, child.index, child.bindings, new NetworkInterface[0]);
                }
            }
        }
        return null;
    }

    public static NetworkInterface getByIndex(int index) throws SocketException {
        if (index < 0) {
            throw new IllegalArgumentException("Interface index can't be negative");
        }
        for (NetworkInterface found : list()) {
            if (found.index == index) {
                return found;
            }
        }
        return null;
    }

    /** An IPv6 address with a scope is bound only where the interface gives it that scope. */
    public static NetworkInterface getByInetAddress(InetAddress addr) throws SocketException {
        Objects.requireNonNull(addr);
        int scope = addr instanceof Inet6Address six ? six.getScopeId() : 0;
        for (NetworkInterface found : list()) {
            for (InetAddress bound : found.addresses()) {
                if (bound.equals(addr)
                        && (scope == 0 || ((Inet6Address) bound).getScopeId() == scope)) {
                    return found;
                }
            }
        }
        return null;
    }

    public static Enumeration<NetworkInterface> getNetworkInterfaces() throws SocketException {
        return Collections.enumeration(Arrays.asList(atLeastOne()));
    }

    public static Stream<NetworkInterface> networkInterfaces() throws SocketException {
        return stream(atLeastOne(), Spliterator.DISTINCT);
    }

    private static NetworkInterface[] atLeastOne() throws SocketException {
        NetworkInterface[] all = list();
        if (all.length == 0) {
            throw new SocketException("No network interfaces configured");
        }
        return all;
    }

    public boolean isUp() throws SocketException {
        return (device().flags & RUNNING) != 0;
    }

    public boolean isLoopback() throws SocketException {
        return (device().flags & LOOPBACK) != 0;
    }

    public boolean isPointToPoint() throws SocketException {
        return (device().flags & POINT_TO_POINT) != 0;
    }

    public boolean supportsMulticast() throws SocketException {
        return (device().flags & MULTICAST) != 0;
    }

    /** Null for a loopback interface and for an address of zeros (fixture `NetworkInterfaces`). */
    public byte[] getHardwareAddress() throws SocketException {
        Device device = device();
        if ((device.flags & LOOPBACK) == 0) {
            for (byte part : device.hardware) {
                if (part != 0) {
                    return device.hardware;
                }
            }
        }
        return null;
    }

    public int getMTU() throws SocketException {
        Device device = records().devices.get(deviceName(name));
        if (device == null || device.mtu < 0) {
            throw new SocketException("No such device (ioctl(SIOCGIFMTU) failed)");
        }
        return device.mtu;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof NetworkInterface other && name.equals(other.name)
                && new HashSet<>(Arrays.asList(addresses()))
                        .equals(new HashSet<>(Arrays.asList(other.addresses())));
    }

    @Override
    public int hashCode() {
        return name.hashCode();
    }

    @Override
    public String toString() {
        return "name:" + name + " (" + name + ")";
    }

    // What follows reads the runtime's records (`net/interfaces.rs`).

    private static final int LINK = 0;
    private static final int IPV4 = 1;
    private static final int RUNNING = 1;
    private static final int LOOPBACK = 2;
    private static final int POINT_TO_POINT = 4;
    private static final int BROADCAST = 8;
    private static final int MULTICAST = 16;

    private record Device(int flags, int index, int mtu, byte[] hardware) {}

    private record Bound(String label, int flags, byte[] address, int prefix, byte[] broadcast) {}

    private record Records(Map<String, Device> devices, List<Bound> bound) {}

    /** The interface an alias such as {@code eth0:1} is one of. */
    private static String deviceName(String label) {
        int colon = label.indexOf(':');
        return colon < 0 ? label : label.substring(0, colon);
    }

    private Device device() throws SocketException {
        Device device = records().devices.get(deviceName(name));
        if (device == null) {
            throw new SocketException("No such device (getFlags() failed)");
        }
        return device;
    }

    /** The links by name, and every IPv4 address and then every IPv6 address. */
    private static Records records() throws SocketException {
        int length = NativeInterfaces.list();
        if (length < 0) {
            throw new SocketException(NativeFiles.message(-length));
        }
        byte[] bytes = new byte[length];
        NativeInterfaces.copy(bytes);
        Map<String, Device> devices = new LinkedHashMap<>();
        List<Bound> four = new ArrayList<>();
        List<Bound> six = new ArrayList<>();
        ByteBuffer in = ByteBuffer.wrap(bytes);
        while (in.hasRemaining()) {
            int kind = in.get();
            String label = new String(take(in, in.get() & 0xff), StandardCharsets.UTF_8);
            int flags = in.get();
            if (kind == LINK) {
                int index = in.getInt();
                int mtu = in.getInt();
                devices.put(label, new Device(flags, index, mtu, take(in, in.get())));
            } else if (kind == IPV4) {
                four.add(new Bound(label, flags, take(in, 4), in.get() & 0xff, take(in, 4)));
            } else if (InetAddress.IPV4_ONLY) {
                take(in, 17);
            } else {
                six.add(new Bound(label, flags, take(in, 16), in.get() & 0xff, null));
            }
        }
        four.addAll(six);
        return new Records(devices, four);
    }

    private static byte[] take(ByteBuffer in, int length) {
        byte[] taken = new byte[length];
        in.get(taken);
        return taken;
    }

    /** The interfaces that have an address, the last one found first. */
    private static NetworkInterface[] list() throws SocketException {
        Records records = records();
        Map<String, Map<String, List<Bound>>> found = new LinkedHashMap<>();
        for (Bound bound : records.bound) {
            String device = deviceName(bound.label);
            Map<String, List<Bound>> labels =
                    found.computeIfAbsent(device, key -> new LinkedHashMap<>());
            labels.computeIfAbsent(device, key -> new ArrayList<>()).add(bound);
            if (!bound.label.equals(device)) {
                labels.computeIfAbsent(bound.label, key -> new ArrayList<>()).add(bound);
            }
        }
        List<NetworkInterface> all = new ArrayList<>();
        found.forEach((device, labels) -> {
            Device link = records.devices.get(device);
            int index = link == null ? -1 : link.index;
            List<NetworkInterface> children = new ArrayList<>();
            labels.forEach((label, bound) -> {
                if (!label.equals(device)) {
                    children.add(0, new NetworkInterface(label, index,
                            bindings(label, index, bound), new NetworkInterface[0]));
                }
            });
            NetworkInterface parent = new NetworkInterface(device, index,
                    bindings(device, index, labels.get(device)),
                    children.toArray(NetworkInterface[]::new));
            for (NetworkInterface child : children) {
                child.parent = parent;
            }
            all.add(0, parent);
        });
        return all.toArray(NetworkInterface[]::new);
    }

    /** An IPv6 address of an interface has its number for a scope and its name in its text. */
    private static InterfaceAddress[] bindings(String name, int index, List<Bound> bound) {
        InterfaceAddress[] bindings = new InterfaceAddress[bound.size()];
        for (int i = 0; i < bindings.length; i++) {
            Bound one = bound.get(bindings.length - 1 - i);
            InetAddress address = one.address.length == Inet4Address.BYTES
                    ? new Inet4Address(null, one.address)
                    : new Inet6Address(null, one.address, index, true, name);
            InetAddress broadcast = one.broadcast != null && (one.flags & BROADCAST) != 0
                    ? new Inet4Address(null, one.broadcast)
                    : null;
            bindings[i] = new InterfaceAddress(address, broadcast, one.prefix);
        }
        return bindings;
    }
}
