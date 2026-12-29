import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** JVM-only oracle setup: sockets with HTTPS endpoint identification. */
public class TlsOracleFactory extends SSLSocketFactory {
    private final SSLSocketFactory delegate;

    public TlsOracleFactory() throws Exception {
        delegate = SSLContext.getDefault().getSocketFactory();
    }

    private Socket checked(Socket socket) {
        SSLSocket tls = (SSLSocket) socket;
        SSLParameters parameters = tls.getSSLParameters();
        parameters.setEndpointIdentificationAlgorithm("HTTPS");
        tls.setSSLParameters(parameters);
        return tls;
    }

    public String[] getDefaultCipherSuites() { return delegate.getDefaultCipherSuites(); }
    public String[] getSupportedCipherSuites() { return delegate.getSupportedCipherSuites(); }
    public Socket createSocket() throws IOException { return checked(delegate.createSocket()); }
    public Socket createSocket(String host, int port) throws IOException {
        return checked(delegate.createSocket(host, port));
    }
    public Socket createSocket(String host, int port, InetAddress local, int localPort) throws IOException {
        return checked(delegate.createSocket(host, port, local, localPort));
    }
    public Socket createSocket(InetAddress host, int port) throws IOException {
        return checked(delegate.createSocket(host, port));
    }
    public Socket createSocket(InetAddress host, int port, InetAddress local, int localPort) throws IOException {
        return checked(delegate.createSocket(host, port, local, localPort));
    }
    public Socket createSocket(Socket socket, String host, int port, boolean close) throws IOException {
        return checked(delegate.createSocket(socket, host, port, close));
    }
}
