import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;
import java.nio.channels.spi.AbstractSelectableChannel;
import java.util.Arrays;

public class ChannelModes {
    interface Call { Object run() throws Exception; }

    static void show(Channel c, Call call) {
        try { System.out.println(call.run() + " " + c.isOpen()); }
        catch (Exception e) { System.out.println(e.getClass().getSimpleName() + " " + c.isOpen()); }
    }

    static class Custom extends AbstractSelectableChannel {
        Custom() { super(null); }
        public int validOps() { return 0; }
        protected void implCloseSelectableChannel() {}
        protected void implConfigureBlocking(boolean mode) throws IOException {
            System.out.println(mode + " " + isBlocking() + " " + Thread.holdsLock(blockingLock()));
            if (mode) throw new IOException();
        }
    }

    static void spi() throws Exception {
        SelectableChannel c = new Custom();
        for (boolean b : new boolean[]{true, false, false, true}) {
            show(c, () -> c.configureBlocking(b) == c);
            System.out.println(c.isBlocking());
        }
        c.close();
        show(c, () -> c.configureBlocking(true));
        show(c, () -> c.configureBlocking(false));
    }

    static final InetSocketAddress LOOP = new InetSocketAddress(InetAddress.getLoopbackAddress(), 0);
    static final InetSocketAddress BAD = InetSocketAddress.createUnresolved("unknown", 7);

    static void states(SocketChannel c, SocketAddress address) {
        var z = ByteBuffer.allocate(0);
        show(c, () -> c.connect(null));
        show(c, () -> c.connect(BAD));
        show(c, () -> c.read(z));
        show(c, () -> c.read(z.asReadOnlyBuffer()));
        show(c, () -> c.read(new ByteBuffer[]{null}));
        show(c, () -> c.write(z));
        show(c, () -> c.write(new ByteBuffer[]{z}));
        show(c, () -> c.write(new ByteBuffer[0], -1, 1));
        show(c, () -> { c.socket().connect(null); return true; });
        show(c, () -> { c.socket().connect(address, -1); return true; });
        show(c, () -> { c.socket().connect(address); return true; });
        show(c, () -> c.getRemoteAddress() != null);
        show(c, () -> c.getLocalAddress() != null);
        show(c, c::isConnected);
        show(c, c::isConnectionPending);
    }

    static void connect(boolean bound, boolean block) throws Exception {
        try (var l = ServerSocketChannel.open(); var c = SocketChannel.open()) {
            c.configureBlocking(false);
            l.configureBlocking(false);
            show(l, l::accept);
            show(l, l.socket()::accept);
            l.bind(LOOP);
            show(l, l::accept);
            show(l, l.socket()::accept);
            var dest = l.getLocalAddress();
            if (bound) c.bind(LOOP);
            states(c, dest);
            show(c, c::finishConnect);
            if (!c.connect(dest)) {
                states(c, dest);
                show(c, () -> c.bind(null));
                show(c, () -> c.connect(dest));
                show(c, () -> { c.socket().bind(null); return true; });
                show(c, c::shutdownInput);
                show(c, c::shutdownOutput);
                c.configureBlocking(true);
                show(c, () -> { c.socket().connect(dest); return true; });
                c.configureBlocking(block);
            }
            while (!c.finishConnect()) {}
            c.configureBlocking(false);
            show(c, c::finishConnect);
            show(c, () -> c.connect(dest));
            states(c, dest);
            l.socket().setSoTimeout(400);
            show(l, () -> { l.socket().accept().close(); return true; });
            l.socket().setSoTimeout(0);
            show(l, () -> { l.socket().accept().close(); return true; });
            try (var second = SocketChannel.open()) {
                second.connect(dest);
                SocketChannel p;
                while ((p = l.accept()) == null) {}
                System.out.println(p.isBlocking() + " " + p.isConnected());
                streams(p);
            }
            c.close();
            states(c, dest);
            show(c, c::finishConnect);
            l.close();
            show(l, l.socket()::accept);
            show(l, l::accept);
        }
    }

    static void streams(SocketChannel p) throws Exception {
        var s = p.socket();
        var in = s.getInputStream();
        var out = s.getOutputStream();
        s.setSoTimeout(500);
        p.configureBlocking(false);
        show(p, in::available);
        show(p, in::read);
        show(p, () -> s.getInputStream().read());
        show(p, () -> { out.write(1); return true; });
        show(p, () -> { s.getOutputStream().write(2); return true; });
        show(p, () -> in.read(new byte[0]));
        show(p, () -> { out.write(new byte[0]); return true; });
        show(p, () -> in.read(new byte[0], 0, 1));
        show(p, () -> { out.write(new byte[0], 0, 1); return true; });
        p.configureBlocking(true);
        out.write(3);
        p.configureBlocking(false);
        p.shutdownInput().shutdownInput();
        show(p, in::read);
        show(p, () -> p.read(ByteBuffer.allocate(0)));
        show(p, () -> p.read(new ByteBuffer[]{ByteBuffer.allocate(1)}));
        p.shutdownOutput().shutdownOutput();
        show(p, () -> { out.write(1); return true; });
        show(p, () -> p.write(ByteBuffer.allocate(0)));
        show(p, () -> p.write(new ByteBuffer[]{ByteBuffer.allocate(1)}));
        show(p, p::finishConnect);
        p.configureBlocking(true).configureBlocking(false);
        in.close();
        show(p, in::read);
        show(p, () -> { out.write(1); return true; });
    }

    static void vectors(boolean reset) throws Exception {
        try (var l = ServerSocketChannel.open(); var c = SocketChannel.open()) {
            l.bind(LOOP);
            c.connect(l.getLocalAddress());
            try (var p = l.accept()) {
                c.configureBlocking(false);
                p.configureBlocking(false);
                var a = ByteBuffer.wrap(new byte[]{0, 1, 2}, 1, 2).asReadOnlyBuffer();
                var b = ByteBuffer.wrap(new byte[]{3, 4, 5});
                var z = ByteBuffer.allocate(0);
                var x = ByteBuffer.allocate(2).position(1);
                var y = ByteBuffer.allocate(6);
                ByteBuffer[] src = {null, a, z, b, null};
                ByteBuffer[] dst = {null, x, z, y, null};
                show(c, () -> c.read(x));
                show(c, () -> c.read(dst, 1, 3));
                show(c, () -> c.read(src, 1, 3));
                while (b.hasRemaining()) {
                    int before = a.position() + b.position();
                    long n = p.write(src, 1, 3);
                    if (a.position() + b.position() != before + n) throw new AssertionError();
                }
                while (y.position() < 4) {
                    int before = x.position() + y.position();
                    long n = c.read(dst, 1, 3);
                    if (n < 0 || x.position() + y.position() != before + n) throw new AssertionError();
                }
                System.out.println(Arrays.toString(x.array()) + Arrays.toString(y.array()));
                if (reset) p.setOption(StandardSocketOptions.SO_LINGER, 0).close();
                else p.shutdownOutput();
                show(c, () -> c.read(z));
                show(c, () -> {
                    long n;
                    do { n = c.read(dst, 1, 3); } while (n == 0);
                    return n;
                });
                show(c, () -> c.read(y));
                show(c, c::finishConnect);
                c.configureBlocking(true).configureBlocking(false);
                if (!reset) {
                    while (c.write(ByteBuffer.wrap(new byte[]{6})) == 0) {}
                    p.configureBlocking(true);
                    System.out.println(p.socket().getInputStream().read());
                }
            }
        }
    }

    public static void main(String[] args) throws Exception {
        spi();
        try (var c = SocketChannel.open()) {
            c.configureBlocking(false);
            show(c, () -> { c.socket().connect(BAD); return true; });
        }
        try (var l = ServerSocketChannel.open().bind(LOOP); var c = SocketChannel.open()) {
            c.configureBlocking(false);
            c.connect(l.getLocalAddress());
            c.close();
            show(c, c::isConnectionPending);
            show(c, c::finishConnect);
        }
        for (boolean b : new boolean[]{false, true}) {
            connect(b, b);
            vectors(b);
            var l = ServerSocketChannel.open().bind(LOOP);
            var dest = l.getLocalAddress();
            l.close();
            var c = SocketChannel.open();
            c.configureBlocking(false);
            show(c, () -> {
                if (!c.connect(dest)) {
                    c.configureBlocking(b);
                    while (!c.finishConnect()) {}
                }
                return c.isConnected();
            });
            show(c, c::isConnectionPending);
            show(c, c::finishConnect);
            c.close();
        }
    }
}
