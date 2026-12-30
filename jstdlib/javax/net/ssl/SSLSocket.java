package javax.net.ssl;

import java.io.IOException;
import java.net.Socket;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.function.BiFunction;

/** A socket whose streams exchange authenticated TLS application data. */
public abstract class SSLSocket extends Socket {
    protected SSLSocket() {}

    protected SSLSocket(String host, int port) throws IOException, UnknownHostException {
        super(host, port);
    }
    protected SSLSocket(InetAddress address, int port) throws IOException { super(address, port); }
    protected SSLSocket(String host, int port, InetAddress local, int localPort)
            throws IOException, UnknownHostException {
        super(host, port, local, localPort);
    }
    protected SSLSocket(InetAddress address, int port, InetAddress local, int localPort) throws IOException {
        super(address, port, local, localPort);
    }

    public abstract SSLSession getSession();
    public abstract void setUseClientMode(boolean mode);
    public abstract boolean getUseClientMode();
    public abstract String[] getSupportedProtocols();
    public abstract String[] getEnabledProtocols();
    public abstract void setEnabledProtocols(String[] protocols);
    public boolean getNeedClientAuth() { return false; }
    public boolean getWantClientAuth() { return false; }
    public boolean getEnableSessionCreation() { return true; }

    public abstract void startHandshake() throws IOException;

    /** The protocols are all that the parameters hold here. */
    public SSLParameters getSSLParameters() {
        SSLParameters parameters = new SSLParameters();
        parameters.setProtocols(getEnabledProtocols());
        return parameters;
    }

    public void setSSLParameters(SSLParameters params) {
        String[] protocols = params.getProtocols();
        if (protocols != null) {
            setEnabledProtocols(protocols);
        }
    }

    public String getApplicationProtocol() {
        throw new UnsupportedOperationException();
    }

    public String getHandshakeApplicationProtocol() {
        throw new UnsupportedOperationException();
    }

    public void setHandshakeApplicationProtocolSelector(
            BiFunction<SSLSocket, List<String>, String> selector) {
        throw new UnsupportedOperationException();
    }

    public BiFunction<SSLSocket, List<String>, String> getHandshakeApplicationProtocolSelector() {
        throw new UnsupportedOperationException();
    }
}
