package brolga.internal.net;

import java.net.InetSocketAddress;
import java.util.Locale;

/**
 * The proxy system properties of the networking properties page. A plain socket links this to
 * learn of a SOCKS proxy, so it links no selector, URI or collection.
 */
public final class ProxyProperties {
    private static final String LOOPBACK = "localhost|127.*|[::1]|0.0.0.0";

    private ProxyProperties() {}

    /**
     * The address of the SOCKS proxy for {@code host}, an IPv6 address being in brackets, or null
     * when none is named or the host is excepted.
     */
    public static InetSocketAddress socks(String host) {
        String name = named("socksProxyHost");
        if (name == null || excepted(host, "socksNonProxyHosts")) {
            return null;
        }
        return InetSocketAddress.createUnresolved(name, port("socksProxyPort", 1080));
    }

    static String named(String property) {
        String value = System.getProperty(property);
        return value == null || value.isEmpty() ? null : value;
    }

    /** A value that is no number, or zero, counts as not set. */
    static int port(String property, int otherwise) {
        Integer port = Integer.getInteger(property);
        return port == null || port == 0 ? otherwise : port;
    }

    /** Loopback stays direct beside a list, and not beside an empty one. */
    static boolean excepted(String host, String exceptions) {
        String listed = System.getProperty(exceptions);
        String direct = listed == null ? LOOPBACK
                : listed.isEmpty() ? "" : listed.concat("|").concat(LOOPBACK);
        String patterns = direct.toLowerCase(Locale.ROOT);
        String lower = host.toLowerCase(Locale.ROOT);
        int from = 0;
        for (int bar = patterns.indexOf('|'); bar >= 0; bar = patterns.indexOf('|', from)) {
            if (matches(patterns.substring(from, bar), lower)) {
                return true;
            }
            from = bar + 1;
        }
        return matches(patterns.substring(from), lower);
    }

    /** A {@code *} stands for anything at either end of a pattern. */
    private static boolean matches(String pattern, String host) {
        boolean head = pattern.startsWith("*");
        boolean tail = pattern.endsWith("*") && pattern.length() > 1;
        String text = pattern.substring(head ? 1 : 0, pattern.length() - (tail ? 1 : 0));
        return head && tail ? host.contains(text)
                : head ? host.endsWith(text)
                : tail ? host.startsWith(text) : host.equals(text);
    }
}
