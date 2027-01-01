import java.io.IOException;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;

/** One polling thread runs the relay, its clients and the targets. */
public class ChannelPollingProxy {
    static final InetSocketAddress LOOP = new InetSocketAddress(InetAddress.getLoopbackAddress(), 0);
    static final long START = System.nanoTime();

    static void checkTime() {
        if (System.nanoTime() - START > 30_000_000_000L) throw new AssertionError("stalled");
    }

    static SocketChannel take(ServerSocketChannel l) throws IOException {
        SocketChannel p;
        while ((p = l.accept()) == null) checkTime();
        p.configureBlocking(false);
        return p;
    }

    static class Pipe {
        final SocketChannel from, to;
        final ByteBuffer queue = ByteBuffer.allocate(16384).limit(0);
        boolean done;

        Pipe(SocketChannel from, SocketChannel to) {
            this.from = from;
            this.to = to;
        }

        void poll() throws IOException {
            if (done) return;
            if (!queue.hasRemaining()) {
                int n = from.read(queue.clear());
                queue.flip();
                if (n < 0) {
                    to.shutdownOutput();
                    done = true;
                    return;
                }
            }
            if (queue.hasRemaining()) to.write(queue);
        }
    }

    static class Relay {
        final SocketChannel client, upstream;
        final Pipe request, response;
        String error;

        Relay(SocketChannel client, SocketAddress target) throws IOException {
            this.client = client;
            upstream = SocketChannel.open();
            upstream.configureBlocking(false);
            request = new Pipe(client, upstream);
            response = new Pipe(upstream, client);
            try { upstream.connect(target); }
            catch (IOException e) { fail(e); }
        }

        void fail(IOException e) throws IOException {
            error = e.getClass().getSimpleName() + " " + client.isOpen() + " " + upstream.isOpen();
            client.close();
            upstream.close();
        }

        void poll() throws IOException {
            if (error != null) return;
            try {
                if (!upstream.finishConnect()) return;
                request.poll();
                response.poll();
            } catch (IOException e) {
                fail(e);
            }
        }
    }

    // Both peers half-close after sending. Compare the entire byte sequence after forwarding.
    static class Peer {
        final SocketChannel channel;
        final ByteBuffer data, received = ByteBuffer.allocate(16384);
        int count;
        boolean eof;

        Peer(SocketChannel channel, int length) {
            this.channel = channel;
            data = ByteBuffer.allocate(length);
            for (int i = 0; i < length; i++) data.put((byte) i);
            data.flip();
        }

        void poll(boolean read) throws IOException {
            if (data.hasRemaining()) {
                channel.write(data);
                if (!data.hasRemaining()) channel.shutdownOutput();
            }
            if (read && !eof) {
                eof = channel.read(received.clear()) < 0;
                received.flip();
                while (received.hasRemaining()) {
                    if (received.get() != (byte) count++) throw new AssertionError("corrupt");
                }
            }
        }
    }

    public static void main(String[] args) throws Exception {
        try (var front = ServerSocketChannel.open().bind(LOOP);
             var back = ServerSocketChannel.open().bind(LOOP)) {
            front.configureBlocking(false);
            back.configureBlocking(false);
            var refused = ServerSocketChannel.open().bind(LOOP);
            var unavailable = refused.getLocalAddress();
            refused.close();
            var relays = new Relay[4];
            var clients = new SocketChannel[4];
            var targets = new SocketChannel[3];
            for (int i = 0; i < 4; i++) {
                var c = clients[i] = SocketChannel.open();
                if (i == 0) c.setOption(StandardSocketOptions.SO_RCVBUF, 16384);
                c.configureBlocking(false);
                c.connect(front.getLocalAddress());
                while (!c.finishConnect()) checkTime();
                var accepted = take(front);
                if (i == 0) accepted.setOption(StandardSocketOptions.SO_SNDBUF, 16384);
                relays[i] = new Relay(accepted, i == 3 ? unavailable : back.getLocalAddress());
                if (i != 3) targets[i] = take(back);
            }
            clients[2].setOption(StandardSocketOptions.SO_LINGER, 0).close();
            var slow = new Peer(clients[0], 1025);
            var fast = new Peer(clients[1], 513);
            var large = new Peer(targets[0], 524288);
            var small = new Peer(targets[1], 257);
            while (!slow.eof || !large.eof || !fast.eof || !small.eof
                    || relays[2].error == null || relays[3].error == null) {
                checkTime();
                for (Relay r : relays) r.poll();
                fast.poll(true);
                small.poll(true);
                slow.poll(fast.eof && small.eof);
                large.poll(true);
            }
            System.out.println(slow.count + " " + large.count + " " + fast.count + " " + small.count);
            for (Relay r : relays) {
                System.out.println(r.error + " " + r.request.done + " " + r.response.done);
                r.client.close();
                r.upstream.close();
            }
            for (SocketChannel c : clients) c.close();
            for (SocketChannel c : targets) c.close();
        }
    }
}
