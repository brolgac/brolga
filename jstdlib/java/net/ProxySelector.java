package java.net;

import java.io.IOException;
import java.util.List;

import brolga.internal.net.SystemProxies;

/** Which proxy a connection to a URI goes through. */
public abstract class ProxySelector {
    private static volatile ProxySelector current = new SystemProxies();

    public ProxySelector() {}

    public static ProxySelector getDefault() {
        return current;
    }

    /** Once a program has set a selector, a plain socket asks it for its SOCKS proxies. */
    public static void setDefault(ProxySelector ps) {
        current = ps;
        SocketRoute.chooser = new SocketRoute.Chooser() {
            @Override
            SocketRoute choose(InetSocketAddress to) throws IOException {
                ProxySelector selector = current;
                return selector == null ? null : SelectedRoute.ask(selector, to);
            }
        };
    }

    public abstract List<Proxy> select(URI uri);

    public abstract void connectFailed(URI uri, SocketAddress sa, IOException ioe);

    /** One proxy for every `http` and `https` URI; none for a null address. */
    public static ProxySelector of(InetSocketAddress proxyAddress) {
        Proxy proxy = proxyAddress == null ? null : new Proxy(Proxy.Type.HTTP, proxyAddress);
        return new ProxySelector() {
            @Override
            public List<Proxy> select(URI uri) {
                if (uri == null) {
                    throw new IllegalArgumentException("URI can't be null");
                }
                String scheme = uri.getScheme();
                if (scheme == null) {
                    throw new IllegalArgumentException("protocol can't be null");
                }
                boolean served = proxy != null
                        && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"));
                return List.of(served ? proxy : Proxy.NO_PROXY);
            }

            @Override
            public void connectFailed(URI uri, SocketAddress sa, IOException ioe) {
                if (uri == null || sa == null || ioe == null) {
                    throw new IllegalArgumentException("Arguments can't be null.");
                }
            }
        };
    }
}
