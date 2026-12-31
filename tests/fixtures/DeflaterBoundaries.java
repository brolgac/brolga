import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Random;
import java.util.zip.*;

/** Parameter boundaries, large read-only dictionaries, final blocks, and single flushes. */
public class DeflaterBoundaries {
    static byte[] finish(Deflater d, byte[] input) {
        d.setInput(input); d.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] room = new byte[input.length * 2 + 1000];
        for (int calls = 0; !d.finished(); calls++) {
            if (calls > 10) throw new AssertionError("finish stalled");
            out.write(room, 0, d.deflate(room));
        }
        return out.toByteArray();
    }
    static void check(byte[] packed, byte[] input, byte[] dictionary, boolean raw) throws Exception {
        try (Inflater d = new Inflater(raw)) {
            if (raw && dictionary != null) d.setDictionary(dictionary);
            d.setInput(packed);
            byte[] actual = new byte[input.length + 1];
            int at = 0;
            while (!d.finished()) {
                int n = d.inflate(actual, at, actual.length - at); at += n;
                if (d.needsDictionary()) d.setDictionary(dictionary);
                else if (n == 0 && !d.finished()) throw new AssertionError("readback stalled");
            }
            if (d.getRemaining() != 0 || !Arrays.equals(input, Arrays.copyOf(actual, at)))
                throw new AssertionError("readback bytes");
        }
    }
    static void dictionary() throws Exception {
        byte[] backing = new byte[100123]; new Random(439).nextBytes(backing);
        int off = 119, size = 90000;
        byte[] dictionary = Arrays.copyOfRange(backing, off, off + size);
        byte[] input = Arrays.copyOfRange(dictionary, dictionary.length - 15000, dictionary.length);
        for (boolean raw : new boolean[] {false, true}) {
            ByteBuffer buffer = ByteBuffer.wrap(backing, 37, backing.length - 37).slice()
                    .position(off - 37).limit(off - 37 + size).asReadOnlyBuffer();
            try (Deflater d = new Deflater(9, raw); Deflater reference = new Deflater(9, raw)) {
                d.setDictionary(buffer); reference.setDictionary(dictionary);
                Adler32 sum = new Adler32(); sum.update(dictionary);
                if (buffer.hasRemaining() || !raw && d.getAdler() != (int) sum.getValue())
                    throw new AssertionError("whole dictionary checksum/position");
                byte[] packed = finish(d, input);
                if (!Arrays.equals(packed, finish(reference, input))) throw new AssertionError("dictionary tail");
                if (packed.length >= input.length / 4) throw new AssertionError("dictionary tail not used");
                check(packed, input, dictionary, raw);
            }
            System.out.println("read-only dictionary " + raw);
        }
    }
    static void empty() {
        byte[] data = new byte[4000];
        for (boolean primed : new boolean[] {false, true})
        for (boolean raw : new boolean[] {false, true}) for (int room : new int[] {0, 10}) {
            for (int old = -1; old <= 9; old++) for (int before = 0; before <= 2; before++)
                for (int next = -1; next <= 9; next++) for (int strategy = 0; strategy <= 2; strategy++) {
                    try (Deflater d = new Deflater(old, raw)) {
                        d.setStrategy(before); d.deflate(new byte[0]);
                        if (primed) d.deflate(new byte[100]);
                        d.deflate(new byte[room]);
                        d.setLevel(next); d.setStrategy(strategy);
                        d.setInput(data);
                        int made = d.deflate(new byte[10000]);
                        // Output size varies; consumption and empty-work transitions do not.
                        System.out.println("empty " + primed + " " + raw + " " + room + " " + old + " " + before
                                + " " + next + " " + strategy + " " + d.needsInput() + " "
                                + d.finished() + " " + d.getBytesRead() + " " + d.getAdler());
                        if (made < 0) throw new AssertionError("negative output");
                    }
                }
        }
    }
    static void capacities() {
        for (int old : new int[] {0, 1, 6}) for (int next : new int[] {0, 1, 6}) {
            if (old == next) continue;
            for (int capacity = 1; capacity <= 64; capacity++) {
                try (Deflater d = new Deflater(old, true)) {
                    byte[] out = new byte[30000];
                    d.setInput(new byte[10]);
                    int at = d.deflate(out);
                    d.setLevel(next);
                    at += d.deflate(out, at, capacity);
                    d.setInput(new byte[10000]); d.finish();
                    int made = d.deflate(out, at, out.length - at);
                    System.out.println("capacity " + old + " " + next + " " + capacity + " "
                            + d.finished() + " " + d.needsInput() + " " + d.getBytesRead()
                            + " " + (made > 10000));
                }
            }
        }
    }
    static void pending() throws Exception {
        byte[] prefix = new byte[50000], data = new byte[20000];
        new Random(134).nextBytes(prefix);
        for (boolean raw : new boolean[] {false, true}) for (int old : new int[] {0, 1, 6}) {
            int next = old == 0 ? 6 : 0;
            try (Deflater d = new Deflater(old, raw)) {
                ByteArrayOutputStream packed = new ByteArrayOutputStream();
                byte[] room = new byte[100000];
                d.setInput(prefix); packed.write(room, 0, d.deflate(room));
                d.setLevel(next);
                packed.write(room, 0, d.deflate(room, 0, 1));
                // Give any incomplete parameter transition room to complete before new input.
                for (int i = 0; i < 3; i++) packed.write(room, 0, d.deflate(room));
                int before = packed.size();
                packed.write(finish(d, data));
                int delta = packed.size() - before;
                if ((delta > data.length) != (next == 0)) throw new AssertionError("pending level lost");
                byte[] all = Arrays.copyOf(prefix, prefix.length + data.length);
                System.arraycopy(data, 0, all, prefix.length, data.length);
                check(packed.toByteArray(), all, null, raw);
                System.out.println("pending level installed " + raw + " " + old);
            }
        }
    }
    static void finalBlock() throws Exception {
        byte[] data = new byte[5000]; new Random(123).nextBytes(data);
        try (Deflater d = new Deflater(6, true)) {
            d.setInput(data); d.finish();
            byte[] out = new byte[10000];
            int at = d.deflate(out, 0, 1);
            // The initial finish consumes the data and begins the last block.
            if (!d.needsInput()) throw new AssertionError("last block not begun");
            d.setInput(new byte[10000]);
            at += d.deflate(out, at, out.length - at);
            System.out.println("dead input " + d.finished() + " " + d.needsInput() + " " + d.getBytesRead());
            check(Arrays.copyOf(out, at), data, null, true);
        }
    }
    static void flushes() throws Exception {
        for (int flush : new int[] {Deflater.SYNC_FLUSH, Deflater.FULL_FLUSH}) {
            try (Deflater d = new Deflater(6, true)) {
                byte[] out = new byte[10000];
                int n = d.deflate(out, 0, out.length, flush);
                // An empty flush has one empty stored block. A duplicate is observable even
                // though it decodes to the same empty plaintext.
                int markers = 0;
                for (int i = 0; i + 3 < n; i++) if (out[i] == 0 && out[i + 1] == 0
                        && out[i + 2] == -1 && out[i + 3] == -1) markers++;
                if (markers != 1 || d.deflate(out, 0, out.length, flush) != 0)
                    throw new AssertionError("flush repeated");
                System.out.println("one flush " + flush);
            }
        }
    }
    public static void main(String[] args) throws Exception {
        dictionary(); empty(); capacities(); pending(); finalBlock(); flushes();
    }
}
