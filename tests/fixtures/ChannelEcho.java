import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;
import java.nio.channels.spi.*;

public class ChannelEcho {
    static <T> void option(NetworkChannel channel, SocketOption<T> name, T value) throws Exception {
        System.out.println(name + " " + channel.supportedOptions().contains(name)
                + " " + (channel.setOption(name, value) == channel));
        T got = channel.getOption(name);
        if (name == StandardSocketOptions.SO_SNDBUF || name == StandardSocketOptions.SO_RCVBUF) {
            System.out.println((Integer) got > 0);
        } else {
            System.out.println(got);
        }
    }

    static void mode(AbstractSelectableChannel channel) {
        SelectableChannel base = channel;
        System.out.println((base.provider() == SelectorProvider.provider()) + " " + base.validOps()
                + " " + base.isBlocking() + " " + (base.blockingLock() == channel.blockingLock()));
    }

    static void echo(String address, boolean adaptor) throws Exception {
        SelectorProvider provider = SelectorProvider.provider();
        try (ServerSocketChannel server = adaptor ? provider.openServerSocketChannel() : ServerSocketChannel.open();
             SocketChannel client = adaptor ? provider.openSocketChannel() : SocketChannel.open()) {
            mode(server);
            mode(client);
            var listener = server.socket();
            var socket = client.socket();
            System.out.println((listener == server.socket()) + " " + (listener.getChannel() == server));
            System.out.println((socket == client.socket()) + " " + (socket.getChannel() == client));
            System.out.println(listener.getReuseAddress() + " " + socket.getReuseAddress());
            option(server, StandardSocketOptions.SO_RCVBUF, 8192);
            option(server, StandardSocketOptions.SO_REUSEADDR, false);
            option(server, StandardSocketOptions.SO_REUSEPORT, true);
            option(client, StandardSocketOptions.SO_REUSEADDR, true);
            option(client, StandardSocketOptions.SO_REUSEPORT, true);
            option(client, StandardSocketOptions.SO_SNDBUF, 8192);
            option(client, StandardSocketOptions.SO_RCVBUF, 8192);
            option(client, StandardSocketOptions.SO_KEEPALIVE, true);
            option(client, StandardSocketOptions.TCP_NODELAY, true);
            option(client, StandardSocketOptions.SO_LINGER, 1);
            option(client, StandardSocketOptions.IP_TOS, 16);
            System.out.println(listener.getReuseAddress() + " " + socket.getKeepAlive());
            socket.setTcpNoDelay(false);
            System.out.println(client.getOption(StandardSocketOptions.TCP_NODELAY));
            var at = new InetSocketAddress(InetAddress.ofLiteral(address), 0);
            if (adaptor) {
                listener.bind(at);
                socket.bind(at);
            } else {
                server.bind(at, -1);
                client.bind(at);
            }
            System.out.println(server.getLocalAddress().equals(listener.getLocalSocketAddress()));
            listener.setSoTimeout(10);
            try { listener.accept(); } catch (SocketTimeoutException expired) { System.out.println(server.isOpen()); }
            if (adaptor) socket.connect(server.getLocalAddress(), 2000);
            else client.connect(server.getLocalAddress());
            try (SocketChannel other = adaptor ? listener.accept().getChannel() : server.accept()) {
                mode(other);
                System.out.println(other.getRemoteAddress().equals(client.getLocalAddress()));
                System.out.println(client.getRemoteAddress().equals(other.socket().getLocalSocketAddress()));
                System.out.println(socket.getPort() == listener.getLocalPort());
                socket.setSoTimeout(10);
                var input = socket.getInputStream();
                try { input.read(); } catch (SocketTimeoutException expired) { System.out.println(client.isOpen()); }
                socket.getOutputStream().write(42);
                ByteBuffer b = ByteBuffer.allocate(1);
                System.out.println(other.read(b));
                System.out.println(other.write(b.flip()));
                System.out.println(input.read());
                other.socket().getOutputStream().write(new byte[]{7, 8});
                System.out.println(client.read(b.clear()) + " " + b.get(0));
                System.out.println(input.read());
                input.close();
                System.out.println(socket.isClosed() + " " + client.isOpen());
            }
            listener.close();
            System.out.println(server.isOpen());
        }
    }

    public static void main(String[] args) throws Exception {
        try (var s = new Socket(); var l = new ServerSocket()) {
            System.out.println(s.getChannel() == null && l.getChannel() == null);
        }
        echo("127.0.0.1", false);
        echo("::1", true);
    }
}
