package javax.net;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketException;
import java.net.UnknownHostException;

/** Creates stream sockets, as specified by the Java 25 API. */
public abstract class SocketFactory {
    protected SocketFactory() {}

    public static SocketFactory getDefault() {
        return new brolga.internal.TcpSocketFactory();
    }

    public Socket createSocket() throws IOException {
        throw new SocketException("Unconnected sockets are not available from this factory");
    }

    public abstract Socket createSocket(String host, int port)
            throws IOException, UnknownHostException;
    public abstract Socket createSocket(String host, int port, InetAddress local, int localPort)
            throws IOException, UnknownHostException;
    public abstract Socket createSocket(InetAddress host, int port) throws IOException;
    public abstract Socket createSocket(InetAddress host, int port, InetAddress local, int localPort)
            throws IOException;
}
