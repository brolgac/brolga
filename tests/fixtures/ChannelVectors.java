import java.net.*;
import java.nio.*;
import java.nio.channels.*;
import java.util.Arrays;

public class ChannelVectors {
    interface Call { long run() throws Exception; }
    static void show(Call call) {
        try { System.out.println(call.run()); }
        catch (Exception failure) { System.out.println(failure.getClass().getName()); }
    }

    static void print(ByteBuffer b) {
        System.out.println(b.position() + " " + b.limit());
    }

    public static void main(String[] args) throws Exception {
        try (var l = ServerSocketChannel.open(); var c = SocketChannel.open()) {
            l.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            c.connect(l.getLocalAddress());
            try (var p = l.accept()) {
                var a = ByteBuffer.wrap(new byte[]{0,1,2,0},1,2).asReadOnlyBuffer();
                var b = ByteBuffer.wrap(new byte[]{0,3,4,5,0},1,3).slice();
                var z = ByteBuffer.allocate(0);
                ByteBuffer[] src = {null, a, z, b, null};
                show(() -> c.write(src, 1, Integer.MAX_VALUE));
                show(() -> c.write(src, -1, 1));
                show(() -> c.write(src));
                show(() -> c.write(src, 1, 3));
                print(a);
                print(b);
                var x = ByteBuffer.allocate(3).position(1);
                var y = ByteBuffer.allocate(6).position(1).slice();
                ByteBuffer[] dst = {null, x, z, y, null};
                show(() -> p.read(dst, 1, Integer.MAX_VALUE));
                show(() -> p.read(dst, 1, -1));
                show(() -> p.read(dst));
                show(() -> p.read(a));
                show(() -> p.read(new ByteBuffer[]{x, a}));
                show(() -> p.read(dst, 1, 3));
                print(x);
                print(y);
                System.out.println(Arrays.toString(x.array()) + " " + Arrays.toString(y.array()));
                show(() -> p.read(dst, 0, 0));
                show(() -> c.write(new ByteBuffer[]{z}));
                ByteBuffer repeated = ByteBuffer.wrap(new byte[]{8, 9});
                show(() -> c.write(new ByteBuffer[]{repeated, repeated}));
                print(repeated);
                var pair = ByteBuffer.allocate(2);
                show(() -> p.read(new ByteBuffer[]{pair, pair}));
                print(pair);
                System.out.println(Arrays.toString(pair.array()));
                var over = new ByteBuffer[1026];
                Arrays.fill(over, ByteBuffer.wrap(new byte[]{7}));
                over[over.length - 1] = null;
                // Non-blocking: a blocking write goes on to every buffer, the null too.
                c.configureBlocking(false);
                long batch = c.write(over);
                c.configureBlocking(true);
                ByteBuffer received = ByteBuffer.allocate((int) batch);
                while (received.hasRemaining()) p.read(received);
                System.out.println(batch > 0 && batch < over.length - 1 && over[0].position() == 1);
                for (byte value : received.array()) if (value != 7) throw new AssertionError();
                var large = ByteBuffer.allocate(1 << 20);
                c.setOption(StandardSocketOptions.SO_SNDBUF, 4096);
                long[] drained = new long[1];
                var reader = Thread.startVirtualThread(() -> {
                    try {
                        ByteBuffer block = ByteBuffer.allocate(65536);
                        int got;
                        while ((got = p.read(block.clear())) > 0) drained[0] += got;
                    } catch (Exception failed) {
                        throw new AssertionError(failed);
                    }
                });
                long n = c.write(new ByteBuffer[]{z, a.rewind(), large});
                System.out.println(n > 0 && n == a.position() + large.position());
                c.shutdownOutput();
                reader.join();
                System.out.println(drained[0] == n);
                show(() -> p.read(new ByteBuffer[]{x.clear()}));
                show(() -> p.read(new ByteBuffer[]{z}));
            }
        }
    }
}
