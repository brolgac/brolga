package javax.net.ssl;

import java.security.NoSuchAlgorithmException;

import brolga.internal.tls.TlsSocketFactory;

/** The default context, which is the only one there is. */
public class SSLContext {
    private static final SSLContext DEFAULT = new SSLContext();

    private SSLContext() {}

    public static SSLContext getDefault() throws NoSuchAlgorithmException {
        return DEFAULT;
    }

    public final String getProtocol() {
        return "Default";
    }

    public final SSLSocketFactory getSocketFactory() {
        return new TlsSocketFactory();
    }

    public final SSLParameters getDefaultSSLParameters() {
        SSLParameters parameters = new SSLParameters();
        parameters.setProtocols(brolga.internal.tls.TlsDefaults.protocols());
        return parameters;
    }
}
