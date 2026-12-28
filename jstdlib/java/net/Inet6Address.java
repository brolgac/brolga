package java.net;

import java.util.Arrays;
import java.util.Objects;

/** An IPv6 address, with the scope it was given, if any: a number or an interface's name. */
public final class Inet6Address extends InetAddress {
    static final int BYTES = 16;

    private final int scope;
    private final boolean scoped;

    /** The interface a literal named its scope by, and null otherwise. */
    private final String interfaceName;

    Inet6Address(String host, byte[] address, int scope, boolean scoped) {
        this(host, address, scope, scoped, null);
    }

    Inet6Address(String host, byte[] address, int scope, boolean scoped, String interfaceName) {
        super(host, address);
        this.scope = scope;
        this.scoped = scoped;
        this.interfaceName = interfaceName;
    }

    @Override
    InetAddress copy() {
        return new Inet6Address(host, address, scope, scoped, interfaceName);
    }

    /** The unscoped address of 16 bytes, which for a mapped IPv4 address is that address. */
    static InetAddress plain(String host, byte[] address) {
        if (isMapped(address)) {
            return new Inet4Address(host, Arrays.copyOfRange(address, 12, BYTES));
        }
        return new Inet6Address(host, address, 0, false);
    }

    /** Whether the bytes are in ::ffff:0:0/96. */
    static boolean isMapped(byte[] address) {
        for (int i = 0; i < 10; i++) {
            if (address[i] != 0) {
                return false;
            }
        }
        return address[10] == -1 && address[11] == -1;
    }

    public static InetAddress ofLiteral(String ipAddressLiteral) {
        Objects.requireNonNull(ipAddressLiteral);
        InetAddress six;
        try {
            six = AddressLiterals.ipv6(ipAddressLiteral);
        } catch (UnknownHostException refused) {
            throw AddressLiterals.invalid(ipAddressLiteral);
        }
        if (six == null) {
            throw AddressLiterals.invalid(ipAddressLiteral);
        }
        return six;
    }

    /** As {@link InetAddress#getByAddress(String, byte[])}, but a mapped address stays one. */
    public static Inet6Address getByAddress(String host, byte[] addr, int scopeId)
            throws UnknownHostException {
        checkLength(addr);
        return new Inet6Address(host, addr.clone(), Math.max(scopeId, 0), scopeId >= 0);
    }

    public static Inet6Address getByAddress(String host, byte[] addr, NetworkInterface nif)
            throws UnknownHostException {
        checkLength(addr);
        Inet6Address unscoped = new Inet6Address(host, addr.clone(), 0, false);
        if (nif == null) {
            return unscoped;
        }
        int kind = unscoped.scopeKind();
        for (InetAddress bound : nif.addresses()) {
            if (bound instanceof Inet6Address six && (kind == 0 || six.scopeKind() == kind)) {
                return new Inet6Address(host, unscoped.address, six.scope, true, nif.getName());
            }
        }
        throw new UnknownHostException("no scope_id found");
    }

    private static void checkLength(byte[] addr) throws UnknownHostException {
        if (addr == null || addr.length != BYTES) {
            throw new UnknownHostException("addr is of illegal length");
        }
    }

    /** 1 for a link-local address, 2 for a site-local one, 0 for any other. */
    int scopeKind() {
        return isLinkLocalAddress() ? 1 : isSiteLocalAddress() ? 2 : 0;
    }

    public int getScopeId() {
        return scope;
    }

    /** The interface the scope was named by, and null for a number or none. */
    public NetworkInterface getScopedInterface() {
        if (interfaceName == null) {
            return null;
        }
        try {
            return NetworkInterface.getByName(interfaceName);
        } catch (SocketException unreadable) {
            return null;
        }
    }

    private boolean zeroUpTo(int end) {
        for (int i = 0; i < end; i++) {
            if (address[i] != 0) {
                return false;
            }
        }
        return true;
    }

    public boolean isIPv4CompatibleAddress() {
        return zeroUpTo(12);
    }

    /** Eight groups in hexadecimal, none left out, then the scope when one was given. */
    @Override
    public String getHostAddress() {
        StringBuilder text = new StringBuilder(46);
        for (int i = 0; i < BYTES; i += 2) {
            if (i > 0) {
                text.append(':');
            }
            text.append(Integer.toHexString((address[i] & 0xff) << 8 | address[i + 1] & 0xff));
        }
        if (scoped) {
            text.append('%');
            if (interfaceName != null) {
                text.append(interfaceName);
            } else {
                text.append(scope);
            }
        }
        return text.toString();
    }

    /**
     * The JVM's value, which the fixture SocketAddresses shows: the sum of the 16 bytes, taken as
     * signed, each times 2 to the power of 24, 16, 8 or 0 by its place in its group of four, in
     * {@code int} arithmetic. The scope has no part, so equal addresses have equal values.
     */
    @Override
    public int hashCode() {
        int sum = 0;
        for (int i = 0; i < BYTES; i++) {
            sum += address[i] << (24 - 8 * (i % 4));
        }
        return sum;
    }

    /** ff00::/8. */
    @Override
    public boolean isMulticastAddress() {
        return address[0] == -1;
    }

    @Override
    public boolean isAnyLocalAddress() {
        return zeroUpTo(BYTES);
    }

    @Override
    public boolean isLoopbackAddress() {
        return zeroUpTo(BYTES - 1) && address[BYTES - 1] == 1;
    }

    /** fe80::/10. */
    @Override
    public boolean isLinkLocalAddress() {
        return (address[0] & 0xff) == 0xfe && (address[1] & 0xc0) == 0x80;
    }

    /** fec0::/10. */
    @Override
    public boolean isSiteLocalAddress() {
        return (address[0] & 0xff) == 0xfe && (address[1] & 0xc0) == 0xc0;
    }

    /** Whether this is a multicast address with the scope value {@code value} of RFC 4291. */
    private boolean multicastScope(int value) {
        return isMulticastAddress() && (address[1] & 0x0f) == value;
    }

    @Override
    public boolean isMCGlobal() {
        return multicastScope(0xe);
    }

    @Override
    public boolean isMCNodeLocal() {
        return multicastScope(0x1);
    }

    @Override
    public boolean isMCLinkLocal() {
        return multicastScope(0x2);
    }

    @Override
    public boolean isMCSiteLocal() {
        return multicastScope(0x5);
    }

    @Override
    public boolean isMCOrgLocal() {
        return multicastScope(0x8);
    }
}
