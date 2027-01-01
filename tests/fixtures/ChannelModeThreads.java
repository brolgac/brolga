import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;
import java.util.concurrent.CountDownLatch;

public class ChannelModeThreads {
    interface Call { Object run() throws Exception; }

    static class Worker {
        final Thread thread;
        String outcome;

        Worker(boolean virtual, Call call) throws Exception {
            CountDownLatch started = new CountDownLatch(1);
            Runnable run = () -> {
                started.countDown();
                try { outcome = String.valueOf(call.run()); }
                catch (Exception e) { outcome = e.getClass().getSimpleName(); }
                outcome += " " + Thread.currentThread().isInterrupted();
            };
            thread = virtual ? Thread.ofVirtual().start(run) : Thread.ofPlatform().start(run);
            started.await();
        }

        void waiting() {
            long start = System.nanoTime();
            while (thread.isAlive() && thread.getState() == Thread.State.RUNNABLE) {
                if (System.nanoTime() - start > 10_000_000_000L) throw new AssertionError("no wait");
                Thread.yield();
            }
        }

        void join() throws Exception {
            thread.join(10000);
            if (thread.isAlive() || outcome == null) throw new AssertionError("no result");
        }

        void finish() throws Exception {
            join();
            System.out.println(outcome);
        }
    }

    static ServerSocketChannel listen() throws Exception {
        return ServerSocketChannel.open().setOption(StandardSocketOptions.SO_RCVBUF, 8192)
                .bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
    }

    static void preinterrupt(boolean virtual) throws Exception {
        try (var l = listen(); var c = SocketChannel.open()) {
            l.configureBlocking(false);
            c.configureBlocking(false);
            Worker io = new Worker(virtual, () -> {
                Thread.currentThread().interrupt();
                System.out.println(l.accept() == null);
                c.connect(l.getLocalAddress());
                while (!c.finishConnect()) {}
                var b = ByteBuffer.allocate(1);
                System.out.println(c.read(b) + " " + c.read(new ByteBuffer[]{b}));
                while (b.hasRemaining()) c.write(b);
                b.clear();
                while (b.hasRemaining()) c.write(new ByteBuffer[]{b});
                c.socket().sendUrgentData(7);
                System.out.println(c.isOpen() + " " + l.isOpen() + " " + Thread.currentThread().isInterrupted());
                c.configureBlocking(true);
                return c.read(b.clear());
            });
            io.finish();
            System.out.println(c.isOpen());
        }
    }

    static void spin(boolean virtual) throws Exception {
        try (var l = listen(); var c = SocketChannel.open()) {
            l.configureBlocking(false);
            c.configureBlocking(false);
            Worker client = new Worker(virtual, () -> {
                Thread.sleep(1);
                c.connect(l.getLocalAddress());
                while (!c.finishConnect()) {}
                Thread.sleep(1);
                var b = ByteBuffer.wrap(new byte[]{17});
                while (b.hasRemaining()) c.write(b);
                return c.isConnected();
            });
            SocketChannel p;
            while ((p = l.accept()) == null) {}
            p.configureBlocking(false);
            var b = ByteBuffer.allocate(1);
            while (p.read(b) == 0) {}
            System.out.println(b.get(0));
            client.finish();
            p.close();
        }
    }

    static void fill(SocketChannel c) throws Exception {
        c.configureBlocking(false);
        var b = ByteBuffer.allocate(131072);
        var pair = new ByteBuffer[]{ByteBuffer.allocate(1), b};
        while (true) {
            while (c.write(b.clear()) > 0) {}
            pair[0].clear();
            b.clear();
            long n = c.write(pair);
            if (n != pair[0].position() + b.position()) throw new AssertionError("positions");
            if (n == 0) break;
        }
        c.configureBlocking(true);
    }

    static void change(boolean virtual, String op, String action) throws Exception {
        // Platform I/O can remain RUNNABLE. Only count a round in which the changer queued.
        for (int round = 0; round < 50; round++) {
            if (queued(virtual, op, action)) return;
        }
        throw new AssertionError("no contention");
    }

    static boolean queued(boolean virtual, String op, String action) throws Exception {
        try (var l = listen(); var c = SocketChannel.open()) {
            boolean accept = op.equals("accept");
            boolean write = op.equals("write");
            SelectableChannel channel = accept ? l : c;
            c.setOption(StandardSocketOptions.SO_SNDBUF, 8192);
            if (!accept) c.connect(l.getLocalAddress());
            try (var peer = accept ? null : l.accept()) {
                if (write) fill(c);
                Worker io = new Worker(virtual, () -> {
                    if (accept) {
                        try (var p = l.accept()) { return p.isBlocking(); }
                    }
                    var b = ByteBuffer.allocate(1);
                    if (write) return c.write(b);
                    if (op.equals("stream")) return c.socket().getInputStream().read();
                    return c.read(new ByteBuffer[]{b});
                });
                if (virtual) io.waiting();
                Worker mode = new Worker(!virtual, () -> channel.configureBlocking(false).isBlocking());
                mode.waiting();
                if (!mode.thread.isAlive() || !channel.isBlocking()) {
                    channel.close();
                    io.join();
                    mode.join();
                    return false;
                }
                switch (action) {
                    case "close" -> channel.close();
                    case "interrupt" -> io.thread.interrupt();
                    case "half" -> {
                        if (write) c.shutdownOutput();
                        else c.shutdownInput();
                    }
                    case "data" -> {
                        if (accept) c.connect(l.getLocalAddress());
                        else peer.socket().getOutputStream().write(23);
                    }
                }
                io.join();
                mode.join();
                // A peer window update can complete a queued write before shutdown.
                if (write && io.outcome.startsWith("1 ")) return false;
                System.out.println(io.outcome);
                System.out.println(mode.outcome);
                System.out.println(channel.isOpen() + " " + channel.isBlocking());
                return true;
            }
        }
    }

    static void finish(boolean virtual, boolean interrupt) throws Exception {
        try (var l = listen(); var c = SocketChannel.open()) {
            c.configureBlocking(false);
            c.connect(l.getLocalAddress());
            c.configureBlocking(true);
            Worker first = new Worker(virtual, () -> {
                if (interrupt) Thread.currentThread().interrupt();
                return c.finishConnect();
            });
            if (!interrupt) {
                Worker second = new Worker(!virtual, c::finishConnect);
                Worker again = new Worker(virtual, () -> {
                    try { return c.connect(l.getLocalAddress()); }
                    catch (ConnectionPendingException pending) {
                        // Neither finisher had the gate yet. Compare the settled result.
                        first.join();
                        return c.connect(l.getLocalAddress());
                    }
                });
                second.finish();
                again.finish();
            }
            first.finish();
            System.out.println(c.isOpen() + " " + c.isConnectionPending() + " " + c.isConnected());
        }
    }

    static void simultaneous(boolean virtual) throws Exception {
        try (var l = listen(); var c = SocketChannel.open(); var d = SocketChannel.open()) {
            Worker one = new Worker(virtual, () -> {
                try (var p = l.accept()) { return p.isConnected(); }
            });
            Worker two = new Worker(!virtual, () -> {
                try (var p = l.accept()) { return p.isConnected(); }
            });
            Worker left = new Worker(virtual, () -> c.connect(l.getLocalAddress()));
            Worker right = new Worker(!virtual, () -> d.connect(l.getLocalAddress()));
            left.finish();
            right.finish();
            one.finish();
            two.finish();
        }
        try (var l = listen(); var c = SocketChannel.open()) {
            c.connect(l.getLocalAddress());
            try (var p = l.accept()) {
                Worker a = new Worker(virtual, () -> c.write(ByteBuffer.allocate(1)));
                Worker b = new Worker(!virtual, () -> c.write(ByteBuffer.allocate(1)));
                Worker x = new Worker(virtual, () -> p.read(ByteBuffer.allocate(1)));
                Worker y = new Worker(!virtual, () -> p.read(ByteBuffer.allocate(1)));
                a.finish();
                b.finish();
                x.finish();
                y.finish();
                Worker first;
                Worker second;
                synchronized (p.blockingLock()) {
                    first = new Worker(virtual, () -> p.configureBlocking(false) == p);
                    second = new Worker(!virtual, () -> p.configureBlocking(false) == p);
                }
                first.finish();
                second.finish();
                System.out.println(p.isBlocking());
            }
        }
    }

    public static void main(String[] args) throws Exception {
        for (boolean virtual : new boolean[]{true, false}) {
            preinterrupt(virtual);
            spin(virtual);
            finish(virtual, false);
            finish(virtual, true);
            simultaneous(virtual);
            change(virtual, "accept", "data");
            change(virtual, "stream", "data");
            change(virtual, "read", "half");
            change(virtual, "read", "close");
            change(virtual, "read", "interrupt");
            change(virtual, "write", "half");
        }
    }
}
