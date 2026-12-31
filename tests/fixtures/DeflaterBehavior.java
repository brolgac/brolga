import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.zip.Adler32;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/** Checks stream meaning and accounting independently of the encoder's chosen representation. */
public class DeflaterBehavior {
    static byte[] data(int size) {
        byte[] bytes = new byte[size];
        int x = 1123;
        for (int i = 0; i < size; i++) {
            x = x * 1664525 + 1013904223;
            bytes[i] = (byte) (i % 7 == 0 ? x >>> 24 : i % 31);
        }
        return bytes;
    }

    static void account(Deflater d, ByteArrayOutputStream packed, byte[] output, int n, long before) {
        if (n < 0 || n > output.length || d.getBytesWritten() - before != n) {
            throw new AssertionError("output count");
        }
        packed.write(output, 0, n);
        if (d.getBytesWritten() != packed.size()) throw new AssertionError("total output");
    }

    static void roundtrip(byte[] packed, byte[] expected, byte[] dictionary, boolean raw) throws Exception {
        try (Inflater z = new Inflater(raw)) {
            if (raw && dictionary != null) z.setDictionary(dictionary);
            z.setInput(packed);
            ByteArrayOutputStream result = new ByteArrayOutputStream();
            byte[] out = new byte[137];
            while (!z.finished()) {
                int n = z.inflate(out);
                result.write(out, 0, n);
                if (z.needsDictionary()) z.setDictionary(dictionary);
                else if (n == 0 && !z.finished()) throw new AssertionError("stalled readback");
            }
            if (!Arrays.equals(result.toByteArray(), expected) || z.getRemaining() != 0) {
                throw new AssertionError("readback");
            }
        }
    }

    static void stream(Deflater d, byte[] input, byte[] dict, boolean raw, int room, int flush,
            boolean change) throws Exception {
        if (dict != null) d.setDictionary(dict);
        byte[] out = new byte[room];
        ByteArrayOutputStream packed = new ByteArrayOutputStream();
        int at = 0;
        while (at < input.length) {
            int count = Math.min(997, input.length - at);
            if (change && at > input.length / 2) {
                d.setLevel(9);
                d.setStrategy(Deflater.HUFFMAN_ONLY);
            }
            d.setInput(input, at, count);
            at += count;
            int made;
            do {
                long before = d.getBytesWritten();
                made = d.deflate(out, 0, out.length, flush);
                account(d, packed, out, made, before);
            } while (!d.needsInput() || flush != Deflater.NO_FLUSH && made == out.length);
            if (d.getBytesRead() != at) throw new AssertionError("input count");
        }
        d.finish();
        while (!d.finished()) {
            long before = d.getBytesWritten();
            int made = d.deflate(out);
            account(d, packed, out, made, before);
        }
        roundtrip(packed.toByteArray(), input, dict, raw);
        Adler32 sum = new Adler32();
        sum.update(input);
        System.out.println(input.length + " " + d.getBytesRead() + " " + d.needsInput() + " "
                + d.finished() + " " + (raw || Integer.toUnsignedLong(d.getAdler()) == sum.getValue()));
    }

    static void buffers() throws Exception {
        byte[] input = data(9000);
        for (int kind = 0; kind < 4; kind++) {
            ByteBuffer from = kind % 2 == 0 ? ByteBuffer.wrap(input.clone()) : ByteBuffer.allocate(input.length);
            if (kind % 2 != 0) { from.put(input); from.flip(); }
            if (kind >= 2) from = from.asReadOnlyBuffer();
            ByteBuffer to = ByteBuffer.allocate(18000);
            try (Deflater d = new Deflater()) {
                d.setInput(from);
                d.finish();
                while (!d.finished()) {
                    int before = to.position();
                    long count = d.getBytesWritten();
                    int n = d.deflate(to);
                    if (n != to.position() - before || n != d.getBytesWritten() - count) throw new AssertionError("positions");
                }
                byte[] packed = new byte[to.position()];
                to.flip(); to.get(packed);
                roundtrip(packed, input, null, false);
                System.out.println("buffer " + kind + " " + from.position() + " " + d.getBytesRead());
            }
        }
        byte[] overlap = Arrays.copyOf(input, 20000);
        try (Deflater d = new Deflater(6, true)) {
            d.setInput(overlap, 0, input.length);
            d.finish();
            int n = d.deflate(overlap);
            roundtrip(Arrays.copyOf(overlap, n), input, null, true);
            System.out.println("overlap " + d.getBytesRead() + " " + d.finished());
        }
    }

    static void restart() throws Exception {
        byte[] input = data(12000), dictionary = data(70000);
        try (Deflater d = new Deflater(6, true)) {
            ByteArrayOutputStream packed = new ByteArrayOutputStream();
            byte[] out = new byte[127];
            d.setInput(input);
            int n;
            do { n = d.deflate(out, 0, out.length, Deflater.FULL_FLUSH); packed.write(out, 0, n); }
            while (!d.needsInput() || n == out.length);
            int split = packed.size();
            d.setInput(input); d.finish();
            while (!d.finished()) { n = d.deflate(out); packed.write(out, 0, n); }
            byte[] encoded = packed.toByteArray();
            roundtrip(Arrays.copyOfRange(encoded, split, encoded.length), input, null, true);
            System.out.println("full flush restarts " + input.length);
            d.reset(); packed.reset();
            d.setInput(input);
            do { n = d.deflate(out, 0, out.length, Deflater.FULL_FLUSH); packed.write(out, 0, n); }
            while (!d.needsInput() || n == out.length);
            split = packed.size();
            d.setDictionary(dictionary);
            byte[] tail = Arrays.copyOfRange(dictionary, dictionary.length - 2000, dictionary.length);
            d.setInput(tail); d.finish();
            while (!d.finished()) { n = d.deflate(out); packed.write(out, 0, n); }
            encoded = packed.toByteArray();
            roundtrip(Arrays.copyOfRange(encoded, split, encoded.length), tail, dictionary, true);
            System.out.println("dictionary after flush " + d.getBytesRead());
        }
    }

    public static void main(String[] args) throws Exception {
        byte[] input = data(5000);
        byte[] dict = data(70000);
        for (int level = -1; level <= 9; level++) {
            for (int strategy = 0; strategy <= 2; strategy++) {
                for (boolean raw : new boolean[] {false, true}) {
                    for (int flush : new int[] {0, 2, 3}) {
                        try (Deflater d = new Deflater(level, raw)) {
                            d.setStrategy(strategy);
                            for (int turn = 0; turn < 2; turn++) {
                                stream(d, input, turn == 0 ? dict : null, raw, flush == 0 ? 1 : 7, flush, turn != 0);
                                d.reset();
                                System.out.println("reset " + d.getBytesRead() + " " + d.getBytesWritten() + " " + d.needsInput() + " " + d.finished());
                            }
                        }
                    }
                }
            }
        }
        buffers();
        restart();
    }
}
