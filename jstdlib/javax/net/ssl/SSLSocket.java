package javax.net.ssl;

import java.io.IOException;
import java.net.Socket;
import java.net.InetAddress;
import java.net.UnknownHostException;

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
    public boolean getUseClientMode() { return true; }
    public boolean getNeedClientAuth() { return false; }
    public boolean getWantClientAuth() { return false; }
    public boolean getEnableSessionCreation() { return true; }

    public abstract void startHandshake() throws IOException;
}
