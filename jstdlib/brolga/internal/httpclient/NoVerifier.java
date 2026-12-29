package brolga.internal.httpclient;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLSession;

/** The default verifier, which accepts nothing that the name check refused. */
public final class NoVerifier implements HostnameVerifier {
    @Override
    public boolean verify(String hostname, SSLSession session) {
        return false;
    }
}
