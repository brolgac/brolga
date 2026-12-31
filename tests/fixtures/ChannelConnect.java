import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;

public class ChannelConnect {
    interface Op { Object run() throws Exception; }
    static void show(Op op) {
        try { System.out.println(op.run()); }
        catch (Exception e) { System.out.println(e.getClass().getSimpleName()); }
    }

    static void invalidBuffers(SocketChannel c) {
        show(() -> c.read((ByteBuffer) null));
        show(() -> c.write((ByteBuffer) null));
        show(() -> c.read(ByteBuffer.allocate(0).asReadOnlyBuffer()));
        show(() -> c.read(new ByteBuffer[]{null}));
        show(() -> c.write(new ByteBuffer[]{null}));
        show(() -> c.read(new ByteBuffer[0], -1, 1));
        show(() -> c.write(new ByteBuffer[0], -1, 1));
    }

    static class Other extends SocketAddress {}

    public static void main(String[] args) throws Exception {
        var loop = new InetSocketAddress(InetAddress.getLoopbackAddress(), 0);
        var unresolved = InetSocketAddress.createUnresolved("unknown", 7);
        var other = new Other();
        var s = ServerSocketChannel.open();
        var c = SocketChannel.open();
        invalidBuffers(c);
        show(s::getLocalAddress);
        show(s::accept);
        show(c::getLocalAddress);
        show(c::getRemoteAddress);
        show(c::finishConnect);
        show(() -> c.read(ByteBuffer.allocate(0)));
        show(() -> c.write(ByteBuffer.allocate(0)));
        show(c::shutdownInput);
        show(c::shutdownOutput);
        show(() -> c.connect(null));
        for (SocketAddress bad : new SocketAddress[]{unresolved, other}) {
            show(() -> c.bind(bad));
            show(() -> s.bind(bad));
            show(() -> c.connect(bad));
        }
        show(() -> c.getOption(null));
        show(() -> s.getOption(StandardSocketOptions.IP_TOS));
        show(() -> c.setOption(StandardSocketOptions.SO_SNDBUF, -1));
        show(() -> c.setOption(StandardSocketOptions.SO_KEEPALIVE, null));
        show(() -> c.setOption(StandardSocketOptions.IP_TOS, 256));
        s.bind(loop);
        SocketAddress dest = s.getLocalAddress();
        show(() -> s.bind(null));
        show(() -> c.connect(dest));
        show(() -> c.connect(dest));
        show(() -> c.bind(null));
        show(c::finishConnect);
        show(c::isConnected);
        show(c::isConnectionPending);
        s.accept().close();
        c.close();
        s.close();
        show(s::accept);
        invalidBuffers(c);
        show(s::getLocalAddress);
        show(c::getLocalAddress);
        show(c::getRemoteAddress);
        show(c::finishConnect);
        show(c::isConnected);
        show(() -> c.connect(dest));
        show(() -> c.read(ByteBuffer.allocate(1)));
        show(() -> c.write(ByteBuffer.allocate(1)));
        show(() -> c.getOption(StandardSocketOptions.SO_KEEPALIVE));
        show(() -> c.socket().getOption(StandardSocketOptions.SO_KEEPALIVE));
        show(() -> s.socket().getOption(StandardSocketOptions.SO_REUSEADDR));
        show(() -> c.getOption(StandardSocketOptions.IP_MULTICAST_LOOP));
        try (var refused = SocketChannel.open()) {
            show(() -> refused.connect(dest));
            show(refused::isOpen);
        }
        try (var any = ServerSocketChannel.open(); var wildcard = SocketChannel.open()) {
            any.bind(null);
            wildcard.bind(null);
            System.out.println(any.socket().getInetAddress().isAnyLocalAddress());
            System.out.println(wildcard.socket().getLocalAddress().isAnyLocalAddress());
            System.out.println(wildcard.connect(any.getLocalAddress()));
            any.accept().close();
        }
    }
}
