package javax.net.ssl;

import brolga.internal.tls.TlsSocketFactory;
import javax.net.SocketFactory;
import java.net.Socket;
import java.io.InputStream;
import java.io.IOException;
import java.util.Objects;

/** The default client factory uses the system OpenSSL and its default trusted roots. */
public abstract class SSLSocketFactory extends SocketFactory {
    public SSLSocketFactory() {}

    public abstract Socket createSocket(Socket socket, String host, int port, boolean autoClose)
            throws IOException;

    public Socket createSocket(Socket socket, InputStream consumed, boolean autoClose) throws IOException {
        Objects.requireNonNull(socket);
        throw new UnsupportedOperationException("Server-mode TLS is not supported");
    }

    public static SocketFactory getDefault() {
        return new TlsSocketFactory();
    }
}
