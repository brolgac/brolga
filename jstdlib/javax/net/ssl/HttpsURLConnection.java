package javax.net.ssl;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Optional;

import brolga.internal.httpclient.NoVerifier;
import brolga.internal.tls.TlsSocketFactory;

/** The connection of an {@code https} URL. The members that give certificates are not here. */
public abstract class HttpsURLConnection extends HttpURLConnection {
    private static HostnameVerifier defaultHostnameVerifier = new NoVerifier();
    private static SSLSocketFactory defaultSocketFactory = new TlsSocketFactory();

    protected HostnameVerifier hostnameVerifier = defaultHostnameVerifier;
    private SSLSocketFactory socketFactory = defaultSocketFactory;

    protected HttpsURLConnection(URL url) {
        super(url);
    }

    public abstract String getCipherSuite();

    public Optional<SSLSession> getSSLSession() {
        return Optional.empty();
    }

    public static void setDefaultHostnameVerifier(HostnameVerifier v) {
        if (v == null) {
            throw new IllegalArgumentException("no default HostnameVerifier specified");
        }
        defaultHostnameVerifier = v;
    }

    public static HostnameVerifier getDefaultHostnameVerifier() {
        return defaultHostnameVerifier;
    }

    public void setHostnameVerifier(HostnameVerifier v) {
        if (v == null) {
            throw new IllegalArgumentException("no HostnameVerifier specified");
        }
        hostnameVerifier = v;
    }

    public HostnameVerifier getHostnameVerifier() {
        return hostnameVerifier;
    }

    public static void setDefaultSSLSocketFactory(SSLSocketFactory sf) {
        if (sf == null) {
            throw new IllegalArgumentException("no default SSLSocketFactory specified");
        }
        defaultSocketFactory = sf;
    }

    public static SSLSocketFactory getDefaultSSLSocketFactory() {
        return defaultSocketFactory;
    }

    public void setSSLSocketFactory(SSLSocketFactory sf) {
        if (sf == null) {
            throw new IllegalArgumentException("no SSLSocketFactory specified");
        }
        socketFactory = sf;
    }

    public SSLSocketFactory getSSLSocketFactory() {
        return socketFactory;
    }
}
