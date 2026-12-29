package brolga.internal.tls;

import javax.net.ssl.SSLException;

import static brolga.internal.tls.TlsConstants.*;

/** What the default context offers, as {@code SSLParameters} says it. */
public final class TlsDefaults {
    private TlsDefaults() {}

    public static String[] protocols() {
        TlsSettings.Versions versions;
        try {
            versions = TlsSettings.read(System::getProperty, TlsSettings::security);
        } catch (SSLException refused) {
            // The first connection reports it.
            versions = new TlsSettings.Versions(TLS_1_2, TLS_1_3);
        }
        if (versions.oldest() == versions.newest()) {
            return new String[] {versions.oldest() == TLS_1_2 ? "TLSv1.2" : "TLSv1.3"};
        }
        return new String[] {"TLSv1.3", "TLSv1.2"};
    }
}
