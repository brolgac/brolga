import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

public class ChannelWaits {
    interface Call { long run() throws Exception; }

    static String result(Call call) {
        try {
            return Long.toString(call.run());
        } catch (Exception e) {
            return e.getClass().getSimpleName();
        }
    }

    static class Wait {
        final Thread task;
        String outcome;

        Wait(Call call) throws Exception {
            CountDownLatch started = new CountDownLatch(1);
            task = Thread.startVirtualThread(() -> {
                started.countDown();
                outcome = result(call) + " interrupt=" + Thread.currentThread().isInterrupted();
            });
            started.await();
            long start = System.nanoTime();
            while (task.isAlive() && task.getState() == Thread.State.RUNNABLE) {
                if (System.nanoTime() - start > 10_000_000_000L) throw new AssertionError("no wait");
                Thread.yield();
            }
        }

        String finish() throws Exception {
            task.join(10000);
            if (task.isAlive()) throw new AssertionError("still waiting");
            return outcome;
        }
    }

    static ServerSocketChannel listen() throws Exception {
        return ServerSocketChannel.open().setOption(StandardSocketOptions.SO_RCVBUF, 4096)
                .bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
    }

    static void accept(boolean view, String action) throws Exception {
        try (var l = listen()) {
            var s = l.socket();
            s.setSoTimeout(action.equals("timeout") ? 20 : 0);
            Call call = () -> {
                if (view) s.accept().close();
                else l.accept().close();
                return 1;
            };
            Wait w = new Wait(call);
            switch (action) {
                case "channel" -> l.close();
                case "socket" -> s.close();
                case "interrupt" -> w.task.interrupt();
                case "timeout" -> {
                    if (!view) {
                        Thread.sleep(40);
                        try (var client = SocketChannel.open()) {
                            client.connect(l.getLocalAddress());
                        }
                    }
                }
            }
            String waited = w.finish();
            try (var client = SocketChannel.open()) {
                if (l.isOpen()) client.connect(l.getLocalAddress());
                System.out.println("accept " + view + " " + action + " " + waited + " "
                        + l.isOpen() + " later=" + result(call) + " " + l.isOpen());
            }
        }
    }

    static final byte[] DATA = new byte[1 << 20];

    static long transfer(String style, boolean write, SocketChannel c, InputStream in,
            OutputStream out, byte[] bytes) throws Exception {
        switch (style) {
            case "byte":
                if (!write) return in.read();
                out.write(1);
                break;
            case "array":
                if (!write) return in.read(bytes);
                out.write(bytes);
                break;
            case "range":
                if (!write) return in.read(bytes, 0, bytes.length);
                out.write(bytes, 0, bytes.length);
                break;
            default:
                var b = ByteBuffer.wrap(bytes);
                if (style.equals("buffer")) return write ? c.write(b) : c.read(b);
                ByteBuffer[] group = {b};
                if (style.equals("vector")) return write ? c.write(group) : c.read(group);
                return write ? c.write(group, 0, 1) : c.read(group, 0, 1);
        }
        return bytes.length;
    }

    /**
     * The system can make room for more bytes while a write waits. When the channel closes at that
     * moment, the write may still succeed, and then the next one finds the channel closed. Such a
     * round says nothing about a write that waits, so another one follows.
     */
    static void exercise(String style, boolean write, String action) throws Exception {
        for (int round = 1; !exercise(style, write, action, round == 50); round++) { }
    }

    /** False for a round to repeat, which prints nothing. */
    static boolean exercise(String style, boolean write, String action, boolean last) throws Exception {
        try (var l = listen(); var c = SocketChannel.open()) {
            c.setOption(StandardSocketOptions.SO_SNDBUF, 4096);
            c.connect(l.getLocalAddress());
            try (var peer = l.accept()) {
                Socket socket = c.socket();
                InputStream in = socket.getInputStream();
                OutputStream out = socket.getOutputStream();
                boolean stream = style.equals("byte") || style.equals("array") || style.equals("range");
                socket.setSoTimeout(action.equals("timeout") || write ? 20 : 0);
                AtomicBoolean draining = new AtomicBoolean();
                byte[] one = new byte[1];
                Call later = () -> transfer(style, write, c, in, out, one);
                Wait w = new Wait(() -> {
                    if (!write) return later.run();
                    // Fill most of the queue in one call before testing single-byte writes.
                    // Non-blocking, as a blocking write returns only when all is written.
                    if (style.equals("byte")) {
                        c.configureBlocking(false);
                        c.write(ByteBuffer.wrap(DATA));
                        c.configureBlocking(true);
                    }
                    do {
                        transfer(style, true, c, in, out, DATA);
                    } while (!draining.get());
                    out.write(2);
                    return 1;
                });
                switch (action) {
                    case "channel" -> c.close();
                    case "socket" -> socket.close();
                    case "input" -> in.close();
                    case "output" -> out.close();
                    case "interrupt" -> w.task.interrupt();
                    case "reset" -> {
                        peer.setOption(StandardSocketOptions.SO_LINGER, 0);
                        peer.close();
                    }
                    case "fin" -> peer.shutdownOutput();
                    case "timeout" -> {
                        if (!stream) {
                            Thread.sleep(40);
                            peer.write(ByteBuffer.wrap(one));
                        }
                    }
                    case "shutdown" -> {
                        if (write) c.shutdownOutput();
                        else c.shutdownInput();
                    }
                    case "view" -> {
                        if (write) socket.shutdownOutput();
                        else socket.shutdownInput();
                    }
                    case "opposite" -> {
                        if (write) {
                            c.shutdownInput();
                            peer.shutdownOutput();
                            draining.set(true);
                            // Let the pending write complete and read through its end marker.
                            peer.socket().setSoTimeout(5000);
                            InputStream received = peer.socket().getInputStream();
                            byte[] block = new byte[16384];
                            int n;
                            do {
                                n = received.read(block);
                                if (n < 0) throw new AssertionError("missing marker");
                            } while (block[n - 1] != 2);
                        } else {
                            c.shutdownOutput();
                            peer.shutdownInput();
                            peer.socket().getOutputStream().write(new byte[2]);
                        }
                    }
                }
                String waited = w.finish();
                if (write && !last && waited.startsWith("ClosedChannelException")) return false;
                if (action.equals("timeout")) peer.write(ByteBuffer.wrap(one));
                String state = " open=" + c.isOpen() + " connected=" + c.isConnected()
                        + " in=" + socket.isInputShutdown() + " out=" + socket.isOutputShutdown();
                System.out.println(style + " " + (write ? "write " : "read ") + action + " "
                        + waited + state + " later=" + result(later) + " " + c.isOpen());
                if (write && socket.isOutputShutdown()) {
                    peer.socket().setSoTimeout(5000);
                    System.out.println("prefix " + (peer.socket().getInputStream().read() >= 0));
                }
                return true;
            }
        }
    }

    public static void main(String[] args) throws Exception {
        for (String action : new String[]{"channel", "socket", "interrupt"}) {
            accept(false, action);
            accept(true, action);
        }
        accept(true, "timeout");
        accept(false, "timeout");
        for (String style : new String[]{"buffer", "vector", "slice", "byte", "array", "range"}) {
            for (boolean write : new boolean[]{false, true}) {
                for (String action : new String[]{"shutdown", "view", "opposite", "channel",
                        "socket", "input", "output", "interrupt", "reset"}) {
                    exercise(style, write, action);
                }
            }
            exercise(style, false, "fin");
            exercise(style, false, "timeout");
        }
    }
}
