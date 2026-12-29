package brolga.internal.tls;

import javax.net.ssl.SSLException;

import static brolga.internal.tls.TlsConstants.*;

/**
 * The JSSE and PKI settings of the Java 25 guides that this library follows or refuses. Each
 * other one allows no more than a stricter connection would, or only tunes it, and is not read.
 */
final class TlsSettings {
    private static final String CONFIGURATION = "algorithms: the system's OpenSSL configuration";
    private static final String PROVIDER = "TLS: the system's OpenSSL";
    private static final String ROOTS = "trusted roots: OpenSSL's, SSL_CERT_FILE, SSL_CERT_DIR";
    private static final String IDENTITY = "client certificates: not supported";
    private static final String REVOCATION = "revocation: not checked";
    private static final String PROTOCOLS = "followed only for TLSv1.2 and TLSv1.3";
    // security.provider.n has no listing call: this many positions are asked.
    private static final int PROVIDERS = 64;

    /** A setting by name, or null. Its own type, so that no program's calls gain a target. */
    interface Lookup {
        String get(String name);
    }

    /** The protocol versions that may be offered, both included. */
    record Versions(int oldest, int newest) {}

    private TlsSettings() {}

    /** A security property the program has set, or null: no property is preset. */
    static String security(String name) {
        return java.security.Security.getProperty(name);
    }

    static Versions read(Lookup system, Lookup security) throws SSLException {
        refuse(security, "jdk.tls.disabledAlgorithms", CONFIGURATION);
        refuse(security, "jdk.tls.legacyAlgorithms", CONFIGURATION);
        refuse(security, "jdk.certpath.disabledAlgorithms", CONFIGURATION);
        refuse(security, "jdk.crypto.disabledAlgorithms", CONFIGURATION);
        refuse(system, "jdk.crypto.disabledAlgorithms", CONFIGURATION);
        refuse(security, "jdk.tls.keyLimits", CONFIGURATION);
        refuse(security, "ssl.KeyManagerFactory.algorithm", IDENTITY);
        refuse(security, "ssl.TrustManagerFactory.algorithm", ROOTS);
        refuse(security, "jdk.security.caDistrustPolicies", ROOTS);
        refuse(security, "ssl.SocketFactory.provider", PROVIDER);
        refuse(security, "jdk.security.provider.preferred", PROVIDER);
        for (int n = 1; n <= PROVIDERS; n++) {
            refuse(security, "security.provider." + n, PROVIDER);
        }
        unless(security, "ocsp.enable", "false", REVOCATION);
        refuse(security, "ocsp.responderURL", REVOCATION);
        refuse(security, "ocsp.responderCertSubjectName", REVOCATION);
        refuse(security, "ocsp.responderCertIssuerName", REVOCATION);
        refuse(security, "ocsp.responderCertSerialNumber", REVOCATION);

        // A file of security properties can hold any of the above.
        refuse(system, "java.security.properties", CONFIGURATION);
        refuse(system, "jdk.tls.client.cipherSuites", CONFIGURATION);
        // Empty means the defaults for these two (JSSE guide, Table 8-3).
        unless(system, "jdk.tls.client.SignatureSchemes", "", CONFIGURATION);
        unless(system, "jdk.tls.namedGroups", "", CONFIGURATION);
        unless(system, "jsse.enableFFDHE", "true", CONFIGURATION);
        unless(system, "jsse.enableSNIExtension", "true", "SNI: always sent for a host name");
        refuse(system, "jdk.tls.client.disableExtensions", CONFIGURATION);
        refuse(system, "jdk.tls.maxCertificateChainLength", CONFIGURATION);
        refuse(system, "jdk.tls.client.maxInboundCertificateChainLength", CONFIGURATION);
        refuse(system, "jdk.tls.maxHandshakeMessageSize", CONFIGURATION);
        refuse(system, "javax.net.ssl.trustStore", ROOTS);
        refuse(system, "javax.net.ssl.trustStoreType", ROOTS);
        refuse(system, "javax.net.ssl.trustStoreProvider", ROOTS);
        refuse(system, "javax.net.ssl.keyStore", IDENTITY);
        refuse(system, "javax.net.ssl.keyStoreType", IDENTITY);
        refuse(system, "javax.net.ssl.keyStoreProvider", IDENTITY);
        unless(system, "com.sun.net.ssl.checkRevocation", "false", REVOCATION);
        unless(system, "com.sun.security.enableCRLDP", "false", REVOCATION);
        return versions(system.get("jdk.tls.client.protocols"));
    }

    private static void refuse(Lookup settings, String name, String instead)
            throws SSLException {
        if (settings.get(name) != null) {
            throw refused(name, instead);
        }
    }

    /** As {@link #refuse}, but for one value, which asks for what happens anyway. */
    private static void unless(Lookup settings, String name, String same, String instead)
            throws SSLException {
        String value = settings.get(name);
        if (value != null && !value.equalsIgnoreCase(same)) {
            throw refused(name, instead);
        }
    }

    private static SSLException refused(String name, String instead) {
        return new SSLException("TLS setting not followed: " + name + " (" + instead + ")");
    }

    // A probe of getEnabledProtocols on the JVM: names are trimmed, and a list with no entry,
    // such as "" or ",", is the default.
    private static Versions versions(String list) throws SSLException {
        boolean older = false;
        boolean newer = false;
        if (list != null) {
            for (String entry : list.split(",")) {
                String name = entry.trim();
                if (name.equals("TLSv1.2")) {
                    older = true;
                } else if (name.equals("TLSv1.3")) {
                    newer = true;
                } else if (!list.isEmpty()) {
                    throw refused("jdk.tls.client.protocols", PROTOCOLS);
                }
            }
        }
        if (older == newer) {
            return new Versions(TLS_1_2, TLS_1_3);
        }
        return older ? new Versions(TLS_1_2, TLS_1_2) : new Versions(TLS_1_3, TLS_1_3);
    }
}
