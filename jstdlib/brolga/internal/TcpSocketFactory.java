package brolga.internal;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import javax.net.SocketFactory;

/** The JDK's ordinary stream socket factory. */
public final class TcpSocketFactory extends SocketFactory {
    @Override public Socket createSocket() { return new Socket(); }
    @Override public Socket createSocket(String host, int port) throws IOException { return new Socket(host, port); }
    @Override public Socket createSocket(String host, int port, InetAddress local, int localPort)
            throws IOException { return new Socket(host, port, local, localPort); }
    @Override public Socket createSocket(InetAddress host, int port) throws IOException { return new Socket(host, port); }
    @Override public Socket createSocket(InetAddress host, int port, InetAddress local, int localPort)
            throws IOException { return new Socket(host, port, local, localPort); }
}
