package brolga.internal.httpserver;

import java.net.InetSocketAddress;

import javax.net.ssl.SSLParameters;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsParameters;

/**
 * The parameters of one connection to the server, and what a configurator's choices leave on offer.
 * Every rule here is what a probe of a JVM's HttpsServer with the default context showed (fixture
 * HttpsServerRefusals).
 */
final class Parameters extends HttpsParameters {
    private final HttpsConfigurator configurator;
    private final InetSocketAddress client;
    private SSLParameters chosen;

    Parameters(HttpsConfigurator configurator, InetSocketAddress client) {
        this.configurator = configurator;
        this.client = client;
    }

    @Override
    public HttpsConfigurator getHttpsConfigurator() {
        return configurator;
    }

    @Override
    public InetSocketAddress getClientAddress() {
        return client;
    }

    /** Kept as it is and read once configure has returned; a null takes it back. */
    @Override
    public void setSSLParameters(SSLParameters params) {
        chosen = params;
    }

    /**
     * Where SSLParameters are set, the deprecated lists mean nothing, and an unknown protocol
     * there fails the connection. Without them each deprecated list counts if this JDK knows
     * every name in it, and is otherwise dropped whole.
     */
    @SuppressWarnings("deprecation")
    Offer offer() {
        String[] protocols;
        String[] suites = null;
        if (chosen != null) {
            protocols = chosen.getProtocols();
            if (protocols != null) {
                for (String name : protocols) {
                    if (!knownProtocol(name)) {
                        throw new IllegalArgumentException("Unsupported protocol: " + name);
                    }
                }
            }
        } else {
            protocols = getProtocols();
            if (protocols != null) {
                for (String name : protocols) {
                    if (!knownProtocol(name)) {
                        protocols = null;
                        break;
                    }
                }
            }
            suites = getCipherSuites();
            if (suites != null) {
                for (String name : suites) {
                    if (Suites.kind(name) == Suites.UNKNOWN) {
                        suites = null;
                        break;
                    }
                }
            }
        }
        boolean tls13 = protocols == null;
        boolean tls12 = protocols == null;
        boolean ssl2Hello = false;
        if (protocols != null) {
            // The older versions are in jdk.tls.disabledAlgorithms, so naming one offers nothing.
            for (String name : protocols) {
                tls13 |= name.equals("TLSv1.3");
                tls12 |= name.equals("TLSv1.2");
                ssl2Hello |= name.equals("SSLv2Hello");
            }
        }
        if (suites != null) {
            boolean for13 = false;
            boolean for12 = false;
            for (String name : suites) {
                int kind = Suites.kind(name);
                for13 |= kind == Suites.TLS_13;
                for12 |= kind == Suites.TLS_12;
            }
            tls13 &= for13;
            tls12 &= for12;
        }
        return new Offer(tls13, tls12, ssl2Hello);
    }

    private static boolean knownProtocol(String name) {
        if (name == null) {
            return false;
        }
        return switch (name) {
            case "TLSv1.3", "TLSv1.2", "TLSv1.1", "TLSv1", "SSLv3", "SSLv2Hello" -> true;
            default -> false;
        };
    }
}
