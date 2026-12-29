package brolga.internal.tls;

import javax.net.ssl.SSLException;

/**
 * Every name of the settings table, unset and set, as a security property and as a system
 * property. This hands the check its own lookups, so that one run walks every name.
 */
public class TlsSettingsNames {
    private static final String[] SECURITY = {
        "jdk.tls.disabledAlgorithms", "jdk.tls.legacyAlgorithms", "jdk.certpath.disabledAlgorithms",
        "jdk.crypto.disabledAlgorithms", "jdk.tls.keyLimits", "jdk.tls.alpnCharset",
        "ssl.KeyManagerFactory.algorithm", "ssl.TrustManagerFactory.algorithm",
        "jdk.security.caDistrustPolicies", "jdk.security.allowNonCaAnchor",
        "ssl.SocketFactory.provider", "ssl.ServerSocketFactory.provider", "cert.provider.x509v1",
        "security.provider.1", "security.provider.64", "jdk.security.provider.preferred",
        "keystore.type", "ocsp.enable", "ocsp.responderURL", "ocsp.responderCertSubjectName",
        "ocsp.responderCertIssuerName", "ocsp.responderCertSerialNumber",
        "com.sun.security.allowedAIALocations", "jdk.tls.server.defaultDHEParameters",
    };

    private static final String[] SYSTEM = {
        "java.security.properties", "jdk.crypto.disabledAlgorithms",
        "com.sun.security.allowedAIALocations", "jdk.security.allowNonCaAnchor",
        "jdk.tls.client.protocols", "jdk.tls.client.cipherSuites",
        "jdk.tls.client.SignatureSchemes", "jdk.tls.namedGroups", "jsse.enableFFDHE",
        "jsse.enableSNIExtension", "jsse.enableMFLNExtension", "jdk.tls.client.disableExtensions",
        "jdk.tls.client.enableCAExtension", "jdk.tls.maxCertificateChainLength",
        "jdk.tls.client.maxInboundCertificateChainLength", "jdk.tls.maxHandshakeMessageSize",
        "jdk.tls.acknowledgeCloseNotify", "jdk.tls.allowUnsafeServerCertChange",
        "sun.security.ssl.allowLegacyHelloMessages", "sun.security.ssl.allowUnsafeRenegotiation",
        "javax.net.ssl.sessionCacheSize", "jdk.tls.client.enableSessionTicketExtension",
        "jdk.tls.client.enableStatusRequestExtension", "javax.net.ssl.trustStore",
        "javax.net.ssl.trustStorePassword", "javax.net.ssl.trustStoreType",
        "javax.net.ssl.trustStoreProvider", "javax.net.ssl.keyStore",
        "javax.net.ssl.keyStorePassword", "javax.net.ssl.keyStoreType",
        "javax.net.ssl.keyStoreProvider", "com.sun.net.ssl.checkRevocation",
        "com.sun.security.enableCRLDP", "com.sun.security.enableAIAcaIssuers",
        "com.sun.security.ocsp.timeout", "com.sun.security.ocsp.readtimeout",
        "com.sun.security.ocsp.clockskew", "com.sun.security.ocsp.useget",
        "com.sun.security.crl.timeout", "com.sun.security.crl.readtimeout",
        "com.sun.security.cert.timeout", "com.sun.security.cert.readtimeout",
        "jdk.security.certpath.ocspNonce", "sun.security.certpath.ldap.cache.lifetime",
        "https.protocols", "https.cipherSuites", "javax.net.debug",
        "jsse.SSLEngine.acceptLargeFragments", "jdk.tls.ephemeralDHKeySize",
        "jdk.tls.server.protocols", "jdk.tls.server.cipherSuites",
        "jdk.tls.server.SignatureSchemes", "jdk.tls.server.disableExtensions",
        "jdk.tls.server.enableSessionTicketExtension",
        "jdk.tls.server.enableStatusRequestExtension",
        "jdk.tls.server.maxInboundCertificateChainLength", "jdk.tls.server.newSessionTicket",
        "jdk.tls.server.sessionTicketTimeout", "jdk.tls.rejectClientInitiatedRenegotiation",
        "jdk.tls.stapling.responseTimeout", "jdk.tls.stapling.responderURI",
        "jdk.tls.stapling.responderOverride", "jdk.tls.stapling.ignoreExtensions",
        "jdk.tls.stapling.cacheSize", "jdk.tls.stapling.cacheLifetime",
    };

    // Refused when set to "x": the other names are of no effect.
    private static final String SECURITY_ACCEPTED =
            " jdk.tls.alpnCharset jdk.security.allowNonCaAnchor ssl.ServerSocketFactory.provider"
            + " cert.provider.x509v1 keystore.type com.sun.security.allowedAIALocations"
            + " jdk.tls.server.defaultDHEParameters ";

    private static final String SYSTEM_REFUSED =
            " java.security.properties jdk.crypto.disabledAlgorithms jdk.tls.client.protocols"
            + " jdk.tls.client.cipherSuites jdk.tls.client.SignatureSchemes jdk.tls.namedGroups"
            + " jsse.enableFFDHE jsse.enableSNIExtension jdk.tls.client.disableExtensions"
            + " jdk.tls.maxCertificateChainLength jdk.tls.client.maxInboundCertificateChainLength"
            + " jdk.tls.maxHandshakeMessageSize javax.net.ssl.trustStore"
            + " javax.net.ssl.trustStoreType javax.net.ssl.trustStoreProvider javax.net.ssl.keyStore"
            + " javax.net.ssl.keyStoreType javax.net.ssl.keyStoreProvider"
            + " com.sun.net.ssl.checkRevocation com.sun.security.enableCRLDP ";

    // The values that can matter: a default spelled either way, its opposite, empty, and lists.
    private static final String[] VALUES = {
        "x", "", "true", "TRUE", "false", "False", ",", "  ", "TLSv1.2", "TLSv1.3",
        "TLSv1.3,TLSv1.2", " TLSv1.2 , TLSv1.3 ", "TLSv1.2,", ",TLSv1.3", "TLSv1.2,,TLSv1.3",
        "TLSv1.1", "TLSv1.1,TLSv1.3", "tlsv1.3", "TLSv1.2;TLSv1.3",
    };

    public static void main(String[] args) {
        TlsSettings.Lookup unset = name -> null;
        System.out.println("unset: " + result(unset, unset));
        for (String set : SECURITY) {
            expect(!SECURITY_ACCEPTED.contains(" " + set + " "),
                    result(unset, name -> name.equals(set) ? "x" : null), "security " + set);
            for (String value : VALUES) {
                System.out.println("security " + set + "=[" + value + "] "
                        + result(unset, name -> name.equals(set) ? value : null));
            }
        }
        for (String set : SYSTEM) {
            expect(SYSTEM_REFUSED.contains(" " + set + " "),
                    result(name -> name.equals(set) ? "x" : null, unset), "system " + set);
            for (String value : VALUES) {
                System.out.println("system " + set + "=[" + value + "] "
                        + result(name -> name.equals(set) ? value : null, unset));
            }
        }
    }

    private static void expect(boolean refused, String result, String set) {
        if (refused == result.startsWith("accepted")) {
            throw new AssertionError(set + ": " + result);
        }
    }

    private static String result(TlsSettings.Lookup system, TlsSettings.Lookup security) {
        try {
            TlsSettings.Versions versions = TlsSettings.read(system, security);
            return "accepted " + versions.oldest() + " " + versions.newest();
        } catch (SSLException refused) {
            return refused.getMessage();
        }
    }
}
