import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.zip.Adler32;
import java.util.zip.CRC32;
import java.util.zip.CRC32C;
import java.util.zip.Checksum;

/**
 * The checksum classes over heap buffers of each kind, the calls that reach a subclass or a
 * program's own Checksum, and what wrong arguments throw.
 */
public class ChecksumBuffers {
    static class Logged implements Checksum {
        public void update(int b) {
            System.out.println("    update(int " + b + ")");
        }

        public void update(byte[] b, int off, int len) {
            System.out.println("    update(byte[" + b.length + "], " + off + ", " + len + ")");
        }

        public long getValue() {
            return 0;
        }

        public void reset() {}
    }

    static class FailsOnSecond extends Logged {
        int calls;

        @Override
        public void update(byte[] b, int off, int len) {
            if (++calls == 2 || b.length < 100) {
                throw new IllegalStateException("call " + calls);
            }
        }
    }

    static class OwnCrc extends CRC32 {
        @Override
        public void update(int b) {
            System.out.println("    OwnCrc.update(int)");
            super.update(b);
        }

        @Override
        public void update(byte[] b, int off, int len) {
            System.out.println("    OwnCrc.update(byte[" + b.length + "], " + off + ", " + len + ")");
            super.update(b, off, len);
        }
    }

    static class OwnAdler extends Adler32 {
        @Override
        public void update(byte[] b, int off, int len) {
            System.out.println("    OwnAdler.update(byte[" + b.length + "], " + off + ", " + len + ")");
            super.update(b, off, len);
        }
    }

    interface Action {
        void run();
    }

    static void attempt(String what, Action action) {
        try {
            action.run();
            System.out.println("  " + what + " ok");
        } catch (ArrayIndexOutOfBoundsException e) {
            System.out.println("  " + what + " " + e.getClass().getName() + " " + e.getMessage());
        } catch (RuntimeException e) {
            System.out.println("  " + what + " " + e.getClass().getName());
        }
    }

    static String state(ByteBuffer b) {
        return "position " + b.position() + " limit " + b.limit();
    }

    static void feed(Checksum sum, String what, ByteBuffer buffer) {
        sum.reset();
        sum.update(buffer);
        System.out.println("  " + what + " " + Long.toHexString(sum.getValue()) + " " + state(buffer));
        sum.update(buffer);
        System.out.println("  " + what + " again " + Long.toHexString(sum.getValue()) + " " + state(buffer));
    }

    static void buffers(Checksum sum) {
        byte[] back = new byte[20000];
        for (int i = 0; i < back.length; i++) {
            back[i] = (byte) (i * 31 + i / 251);
        }
        for (ByteOrder order : new ByteOrder[] {ByteOrder.BIG_ENDIAN, ByteOrder.LITTLE_ENDIAN}) {
            System.out.println(" " + order);
            feed(sum, "wrap", ByteBuffer.wrap(back).order(order));
            feed(sum, "window", ByteBuffer.wrap(back, 100, 5000).order(order));
            ByteBuffer slice = ByteBuffer.wrap(back, 100, 5000).slice().order(order);
            slice.position(3);
            feed(sum, "slice", slice);
            ByteBuffer twice = slice.duplicate();
            twice.position(7);
            twice.limit(4000);
            feed(sum, "slice of a slice", twice.slice().order(order));
            ByteBuffer only = ByteBuffer.wrap(back).asReadOnlyBuffer().order(order);
            only.position(7);
            feed(sum, "read-only", only);
            ByteBuffer onlySlice = ByteBuffer.wrap(back, 13, 9000).slice().asReadOnlyBuffer().order(order);
            onlySlice.position(1);
            feed(sum, "read-only slice", onlySlice);
            ByteBuffer filled = ByteBuffer.allocate(4096 * 2).order(order);
            while (filled.remaining() >= 8) {
                filled.putLong(filled.position() * 0x0101010101L);
            }
            filled.flip();
            feed(sum, "filled", filled);
        }
        ByteBuffer empty = ByteBuffer.allocate(5);
        empty.limit(0);
        feed(sum, "empty", empty);
        feed(sum, "empty read-only", empty.asReadOnlyBuffer());
    }

    static void wrong(Checksum sum) {
        sum.reset();
        attempt("null array", () -> sum.update((byte[]) null));
        attempt("null array and range", () -> sum.update(null, 0, 0));
        attempt("null buffer", () -> sum.update((ByteBuffer) null));
        int[][] ranges = {
            {-1, 0}, {0, -1}, {0, 11}, {11, 0}, {10, 0}, {5, 6}, {1, Integer.MAX_VALUE}, {Integer.MAX_VALUE, 1},
            {-1, 2}, {Integer.MIN_VALUE, Integer.MIN_VALUE}, {0, 10},
        };
        for (int[] range : ranges) {
            attempt("range " + range[0] + " " + range[1], () -> sum.update(new byte[10], range[0], range[1]));
        }
        System.out.println("  value " + Long.toHexString(sum.getValue()));
    }

    static void userChecksum() {
        System.out.println("default methods");
        Checksum log = new Logged();
        byte[] back = new byte[20000];
        log.update(new byte[0]);
        log.update(new byte[3]);
        attempt("null array", () -> log.update((byte[]) null));
        attempt("null buffer", () -> log.update((ByteBuffer) null));
        ByteBuffer window = ByteBuffer.wrap(back, 100, 50);
        log.update(window);
        System.out.println("  " + state(window));
        ByteBuffer slice = ByteBuffer.wrap(back, 100, 50).slice();
        slice.position(3);
        log.update(slice);
        System.out.println("  " + state(slice));
        ByteBuffer only = ByteBuffer.wrap(back).asReadOnlyBuffer();
        only.position(7);
        log.update(only);
        System.out.println("  " + state(only));
        log.update(ByteBuffer.wrap(back, 0, 10).asReadOnlyBuffer());
        log.update(ByteBuffer.wrap(back, 10, 0));
        ByteBuffer chunked = ByteBuffer.wrap(back, 0, 10000).asReadOnlyBuffer();
        attempt("throwing on the second chunk", () -> new FailsOnSecond().update(chunked));
        System.out.println("  " + state(chunked));
        ByteBuffer heap = ByteBuffer.wrap(new byte[50]);
        attempt("throwing from a heap buffer", () -> new FailsOnSecond().update(heap));
        System.out.println("  " + state(heap));
    }

    static void overrides(Checksum sum) {
        System.out.println(" byte[]");
        sum.update(new byte[3]);
        System.out.println(" heap buffer");
        sum.update(ByteBuffer.wrap(new byte[3]));
        System.out.println(" read-only buffer");
        ByteBuffer only = ByteBuffer.wrap(new byte[10000]).asReadOnlyBuffer();
        only.position(1);
        sum.update(only);
        System.out.println(" int");
        sum.update(5);
        System.out.println(" value " + Long.toHexString(sum.getValue()) + " " + state(only));
    }

    public static void main(String[] args) {
        Checksum[] sums = {new CRC32(), new CRC32C(), new Adler32()};
        String[] names = {"CRC32", "CRC32C", "Adler32"};
        for (int i = 0; i < sums.length; i++) {
            System.out.println(names[i]);
            buffers(sums[i]);
            wrong(sums[i]);
        }
        userChecksum();
        System.out.println("subclasses");
        overrides(new OwnCrc());
        overrides(new OwnAdler());
    }
}
