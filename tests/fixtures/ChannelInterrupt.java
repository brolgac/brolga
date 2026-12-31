import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;
import java.util.concurrent.CountDownLatch;

public class ChannelInterrupt {
    interface Call { int run() throws Exception; }

    static class Wait {
        final Thread worker;
        String outcome;

        Wait(boolean virtual, Call call) throws Exception {
            CountDownLatch started = new CountDownLatch(1);
            Runnable action = () -> {
                started.countDown();
                try {
                    outcome = Integer.toString(call.run());
                } catch (Exception ex) {
                    outcome = ex.getClass().getSimpleName();
                }
                outcome += " " + Thread.currentThread().isInterrupted();
            };
            worker = virtual ? Thread.ofVirtual().start(action) : Thread.ofPlatform().start(action);
            started.await();
            // Platform socket calls can stay RUNNABLE on the JVM even when blocked.
            if (virtual) {
                long start = System.nanoTime();
                while (worker.isAlive() && worker.getState() == Thread.State.RUNNABLE) {
                    if (System.nanoTime() - start > 5_000_000_000L) throw new AssertionError();
                    Thread.yield();
                }
            }
        }

        void finish() throws Exception {
            worker.join();
            System.out.println(outcome);
        }
    }

    static ServerSocketChannel listen() throws Exception {
        return ServerSocketChannel.open().bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
    }

    static void accept(boolean virtual, boolean stream, boolean interrupt) throws Exception {
        ServerSocketChannel l = listen();
        ServerSocket view = l.socket();
        Wait w = new Wait(virtual, () -> stream ? view.accept().getPort() : l.accept().validOps());
        if (interrupt) w.worker.interrupt();
        else view.close();
        w.finish();
        System.out.println(l.isOpen());
    }

    static void transfer(boolean virtual, boolean stream, boolean write, String action) throws Exception {
        try (var l = listen(); var c = SocketChannel.open()) {
            c.setOption(StandardSocketOptions.SO_SNDBUF, 4096);
            c.connect(l.getLocalAddress());
            try (var peer = l.accept()) {
                peer.setOption(StandardSocketOptions.SO_RCVBUF, 4096);
                var input = c.socket().getInputStream();
                var output = c.socket().getOutputStream();
                ByteBuffer data = ByteBuffer.allocate(write ? 65536 : 1);
                Wait w = new Wait(virtual, () -> {
                    if (!write) return stream ? input.read() : c.read(data);
                    while (true) {
                        if (stream) output.write(data.array());
                        else c.write(data.clear());
                    }
                });
                switch (action) {
                    case "interrupt" -> w.worker.interrupt();
                    case "close" -> c.socket().close();
                    case "half" -> {
                        if (write) c.shutdownOutput();
                        else c.shutdownInput();
                    }
                }
                w.finish();
                System.out.println(c.isOpen());
            }
        }
    }

    static void queued() throws Exception {
        try (var l = listen(); var c = SocketChannel.open()) {
            c.connect(l.getLocalAddress());
            try (var peer = l.accept()) {
                Wait reading = new Wait(true, () -> c.read(ByteBuffer.allocate(1)));
                Wait next = new Wait(true, () -> c.socket().getInputStream().read());
                System.out.println(c.write(ByteBuffer.wrap(new byte[]{4})));
                System.out.println(peer.read(ByteBuffer.allocate(1)));
                reading.worker.interrupt();
                reading.finish();
                next.finish();
            }
        }
    }

    static void preexisting(boolean urgent) throws Exception {
        try (var l = listen(); var c = SocketChannel.open()) {
            c.connect(l.getLocalAddress());
            try (var peer = l.accept()) {
                Thread.currentThread().interrupt();
                try {
                    if (urgent) c.socket().sendUrgentData(42);
                    else c.read(ByteBuffer.allocate(1));
                }
                catch (ClosedByInterruptException ex) { System.out.println(c.isOpen() + " " + Thread.interrupted()); }
                peer.close();
            }
        }
    }

    public static void main(String[] args) throws Exception {
        preexisting(true);
        preexisting(false);
        queued();
        for (boolean stream : new boolean[]{true, false}) {
            for (boolean virtual : new boolean[]{true, false}) {
                accept(virtual, stream, true);
                transfer(virtual, stream, false, "interrupt");
                transfer(virtual, stream, true, "interrupt");
            }
            accept(true, stream, false);
            transfer(true, stream, false, "close");
            transfer(true, stream, false, "half");
        }
        transfer(true, false, true, "half");
    }
}
