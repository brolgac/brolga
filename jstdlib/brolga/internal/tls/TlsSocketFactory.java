package brolga.internal.tls;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.util.Objects;
import javax.net.ssl.SSLSocketFactory;

/** Creates default connected TLS clients, keeping the requested identity separate from DNS. */
public final class TlsSocketFactory extends SSLSocketFactory {
    @Override
    public Socket createSocket() {
        return new TlsSocket();
    }

    static TlsRecords engine(String name) throws IOException {
        byte[] address = null;
        try {
            address = InetAddress.ofLiteral(name).getAddress();
        } catch (IllegalArgumentException dns) {
            // A DNS reference identity is retained independently of its resolution.
        }
        return new TlsRecords(name, address);
    }

    static void port(int port) {
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("Port out of range: " + port);
        }
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException {
        return connect(host, port, null, 0, false);
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress local, int localPort)
            throws IOException {
        return connect(host, port, local, localPort, true);
    }

    private static Socket connect(String host, int port, InetAddress local, int localPort, boolean bind)
            throws IOException {
        port(port);
        port(localPort);
        String name = host == null ? "localhost" : host;
        TlsRecords records = engine(name);
        try {
            Socket socket = bind ? new Socket(host, port, local, localPort) : new Socket(host, port);
            return new TlsSocket(records, socket, true, true, name, port);
        } catch (Throwable failed) {
            records.close();
            throw failed;
        }
    }

    @Override
    public Socket createSocket(InetAddress address, int port) throws IOException {
        return connect(address, port, null, 0, false);
    }

    @Override
    public Socket createSocket(InetAddress address, int port, InetAddress local, int localPort)
            throws IOException {
        return connect(address, port, local, localPort, true);
    }

    private static Socket connect(InetAddress address, int port, InetAddress local, int localPort, boolean bind)
            throws IOException {
        port(port);
        port(localPort);
        // The bytes are the identity. A name the address was made with is only refused if unusable.
        TlsRecords records = new TlsRecords(
                InetAddress.__jrtCreationName(Objects.requireNonNull(address)), address.getAddress());
        try {
            Socket socket = bind ? new Socket(address, port, local, localPort) : new Socket(address, port);
            return new TlsSocket(records, socket, true, true, address.getHostAddress(), port);
        } catch (Throwable failed) {
            records.close();
            throw failed;
        }
    }
    @Override
    public Socket createSocket(Socket socket, String host, int port, boolean autoClose) throws IOException {
        Objects.requireNonNull(socket);
        port(port);
        if (!socket.isConnected() || socket.isClosed()) {
            throw new java.net.SocketException("The underlying socket must be connected and open");
        }
        String name = host;
        if (name == null) {
            if (socket.getInetAddress() == null) {
                throw new javax.net.ssl.SSLHandshakeException("TLS expected a peer identity");
            }
            name = socket.getInetAddress().getHostAddress();
        }
        TlsRecords records = engine(name);
        try {
            return new TlsSocket(records, socket, autoClose, false, name, socket.getPort());
        } catch (Throwable failed) {
            records.close();
            throw failed;
        }
    }
}
