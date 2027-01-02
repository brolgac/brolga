import java.io.IOException;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;
import java.util.Arrays;

// A blocking SocketChannel write returns when all is written, on platform and virtual threads.
// WRITE_WHOLE runs the cases where OpenJDK writes less, and the documentation decides.
public class ChannelWrite {
    static final int[] SIZES = {1, 65535, 65536, 65537, 100_000, 4 << 20};
    static final String[] KINDS = {"heap", "read-only", "slice", "several", "range"};

    static byte at(long index) {
        return (byte) (index * 31 + index / 251);
    }

    static byte[] pattern(int from, int length) {
        var bytes = new byte[length];
        for (int i = 0; i < length; i++) bytes[i] = at(from + i);
        return bytes;
    }

    /** Buffers over {@code size} bytes of the pattern, and which of them a call is given. */
    record Data(ByteBuffer[] buffers, int offset, int length, boolean single) {
        static Data of(String kind, int size) {
            switch (kind) {
                case "heap", "read-only" -> {
                    var buffer = ByteBuffer.wrap(pattern(0, size));
                    if (kind.equals("read-only")) buffer = buffer.asReadOnlyBuffer();
                    return new Data(new ByteBuffer[] {buffer}, 0, 1, true);
                }
                case "slice" -> {
                    var bytes = new byte[size + 10];
                    System.arraycopy(pattern(0, size), 0, bytes, 7, size);
                    var buffer = ByteBuffer.wrap(bytes, 4, size + 3).slice().position(3);
                    return new Data(new ByteBuffer[] {buffer}, 0, 1, true);
                }
                default -> {
                    int a = size / 3;
                    int b = size - a - size / 3;
                    var parts = new ByteBuffer[] {
                        ByteBuffer.wrap(pattern(0, a)), ByteBuffer.allocate(0),
                        ByteBuffer.wrap(pattern(a, b)).asReadOnlyBuffer(),
                        ByteBuffer.wrap(pattern(a + b, size - a - b))};
                    if (kind.equals("several")) return new Data(parts, 0, parts.length, false);
                    var around = new ByteBuffer[parts.length + 2];
                    around[0] = ByteBuffer.allocate(5);
                    System.arraycopy(parts, 0, around, 1, parts.length);
                    around[around.length - 1] = ByteBuffer.allocate(5);
                    return new Data(around, 1, parts.length, false);
                }
            }
        }

        /** {@code count} buffers of {@code each} bytes, some read-only and every seventh empty. */
        static Data many(int count, int each) {
            var buffers = new ByteBuffer[count];
            int at = 0;
            for (int i = 0; i < count; i++) {
                int n = i % 7 == 3 ? 0 : each;
                var buffer = ByteBuffer.wrap(pattern(at, n));
                buffers[i] = i % 5 == 1 ? buffer.asReadOnlyBuffer() : buffer;
                at += n;
            }
            return new Data(buffers, 0, count, false);
        }

        long left() {
            long left = 0;
            for (int i = offset; i < offset + length; i++) left += buffers[i].remaining();
            return left;
        }

        long write(SocketChannel to) throws IOException {
            if (single) return to.write(buffers[0]);
            if (offset == 0 && length == buffers.length) return to.write(buffers);
            return to.write(buffers, offset, length);
        }
    }

    static final class Reader extends Thread {
        private final SocketChannel from;
        private final boolean slow;
        long count;
        boolean intact = true;

        Reader(SocketChannel from, boolean slow) {
            this.from = from;
            this.slow = slow;
        }

        public void run() {
            var chunk = ByteBuffer.allocate(8192);
            try {
                int reads = 0;
                for (int n = from.read(chunk); n >= 0; n = from.read(chunk.clear())) {
                    for (int i = 0; i < n; i++) intact &= chunk.get(i) == at(count + i);
                    count += n;
                    if (slow && ++reads % 16 == 0) Thread.sleep(1);
                }
            } catch (IOException | InterruptedException e) {
                System.out.println("reader " + e);
            }
        }
    }

    record Pair(ServerSocketChannel server, SocketChannel writer, SocketChannel peer) implements AutoCloseable {
        static Pair open(boolean small) throws IOException {
            var server = ServerSocketChannel.open()
                    .bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            var writer = SocketChannel.open();
            if (small) writer.setOption(StandardSocketOptions.SO_SNDBUF, 4096);
            writer.connect(server.getLocalAddress());
            var peer = server.accept();
            if (small) peer.setOption(StandardSocketOptions.SO_RCVBUF, 4096);
            return new Pair(server, writer, peer);
        }

        public void close() throws IOException {
            writer.close();
            peer.close();
            server.close();
        }
    }

    static Thread start(boolean virtual, Runnable action) {
        return virtual ? Thread.ofVirtual().start(action) : Thread.ofPlatform().start(action);
    }

    static String who(boolean virtual) {
        return virtual ? "virtual" : "platform";
    }

    /** One call of write, and whether what it says, took and sent agree. */
    static String transfer(Data data, boolean virtual, boolean blocking) throws Exception {
        try (var pair = Pair.open(false)) {
            pair.writer().configureBlocking(blocking);
            long asked = data.left();
            var reader = new Reader(pair.peer(), asked > 1_000_000);
            reader.start();
            var wrote = new long[] {-1};
            start(virtual, () -> {
                try {
                    wrote[0] = data.write(pair.writer());
                } catch (IOException e) {
                    System.out.println("writer " + e);
                }
            }).join();
            pair.writer().shutdownOutput();
            reader.join();
            boolean agree = data.left() == asked - wrote[0] && reader.count == wrote[0] && reader.intact;
            for (int i = 0; i < data.buffers().length; i++) {
                if (i < data.offset() || i >= data.offset() + data.length()) {
                    agree &= data.buffers()[i].position() == 0;
                }
            }
            if (blocking) return "all " + (wrote[0] == asked) + " agree " + agree;
            // A non-blocking write may take less. Up to 64 KiB, a new connection takes it all.
            agree &= wrote[0] > 0 && wrote[0] <= asked && (asked > 65536 || wrote[0] == asked);
            return "agree " + agree;
        }
    }

    static void fullQueue(boolean virtual) throws Exception {
        try (var pair = Pair.open(true)) {
            pair.writer().configureBlocking(false);
            var data = ByteBuffer.allocate(1 << 16);
            var zero = new boolean[1];
            start(virtual, () -> {
                try {
                    for (int i = 0; i < 10_000 && !zero[0]; i++) zero[0] = pair.writer().write(data.clear()) == 0;
                } catch (IOException e) {
                    System.out.println("writer " + e);
                }
            }).join();
            System.out.println(who(virtual) + " non-blocking full queue gives 0 " + zero[0]);
        }
    }

    /** What a long write that waits for its peer does when {@code event} happens. */
    static void during(String event, boolean virtual, boolean several) throws Exception {
        try (var pair = Pair.open(true)) {
            var data = Data.of(several ? "several" : "heap", 8 << 20);
            var outcome = new String[1];
            Runnable write = () -> {
                try {
                    outcome[0] = "returned after " + (data.write(pair.writer()) == 8 << 20 ? "all" : "a part");
                } catch (IOException e) {
                    outcome[0] = e.getClass().getName();
                }
                outcome[0] += " open " + pair.writer().isOpen() + " interrupted " + Thread.currentThread().isInterrupted();
            };
            var thread = start(virtual, write);
            Thread.sleep(200);
            boolean waiting = thread.isAlive();
            switch (event) {
                case "close" -> pair.writer().close();
                case "interrupt" -> thread.interrupt();
                case "shutdownOutput" -> pair.writer().shutdownOutput();
                default -> {
                    pair.peer().setOption(StandardSocketOptions.SO_LINGER, 0);
                    pair.peer().close();
                }
            }
            thread.join();
            long left = data.left();
            System.out.println(event + " " + who(virtual) + (several ? " several" : "") + " waiting " + waiting
                    + " " + outcome[0] + " partly " + (left > 0 && left < 8 << 20));
        }
    }

    static void interruptedBefore(boolean virtual) throws Exception {
        try (var pair = Pair.open(false)) {
            start(virtual, () -> {
                Thread.currentThread().interrupt();
                var data = ByteBuffer.allocate(100_000);
                try {
                    pair.writer().write(data);
                } catch (IOException e) {
                    System.out.println(who(virtual) + " interrupted before " + e.getClass().getName() + " "
                            + pair.writer().isOpen() + " " + Thread.currentThread().isInterrupted() + " " + data.position());
                }
            }).join();
        }
    }

    public static void main(String[] args) throws Exception {
        if (System.getenv("WRITE_WHOLE") != null) {
            whole();
            return;
        }
        for (boolean virtual : new boolean[] {false, true}) {
            for (boolean blocking : new boolean[] {true, false}) {
                for (int size : SIZES) {
                    // A JVM's virtual thread can return early from a long blocking write.
                    if (virtual && blocking && size > 100_000) continue;
                    for (var kind : KINDS) {
                        System.out.println(who(virtual) + (blocking ? " blocking " : " non-blocking ") + kind
                                + " " + size + " " + transfer(Data.of(kind, size), virtual, blocking));
                    }
                }
                // Under the system's limit of buffers in one call, which is 1024 here.
                System.out.println(who(virtual) + (blocking ? " blocking" : " non-blocking") + " 100 buffers "
                        + transfer(Data.many(100, 1000), virtual, blocking));
            }
            fullQueue(virtual);
            interruptedBefore(virtual);
        }
        during("interrupt", false, false);
        during("interrupt", false, true);
    }

    static void whole() throws Exception {
        for (boolean virtual : new boolean[] {false, true}) {
            for (var kind : KINDS) {
                System.out.println(who(virtual) + " " + kind + " " + transfer(Data.of(kind, 4 << 20), virtual, true));
            }
            for (int count : new int[] {1200, 3000}) {
                for (int each : new int[] {2, 200}) {
                    System.out.println(who(virtual) + " " + count + " buffers of " + each + " "
                            + transfer(Data.many(count, each), virtual, true));
                }
            }
        }
        for (var event : new String[] {"close", "interrupt", "shutdownOutput", "reset"}) {
            for (boolean virtual : new boolean[] {false, true}) {
                during(event, virtual, false);
                during(event, virtual, true);
            }
        }
    }
}
