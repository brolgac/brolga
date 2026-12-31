import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.zip.*;

/** Independent encoders exchange framed streams; every decoder checks their actual meaning. */
public class CompareDeflate {
    static long streams;
    static long bytes;
    static final CRC32 checksum = new CRC32();
    static final CRC32 observations = new CRC32();
    static long observed;
    static DataOutputStream records;

    static void array(DataOutputStream out, byte[] value) throws IOException {
        out.writeInt(value == null ? -1 : value.length);
        if (value != null) out.write(value);
    }

    static byte[] array(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n == -1) return null;
        byte[] value = new byte[n];
        in.readFully(value);
        return value;
    }

    static void decode(byte[] packed, byte[] plain, byte[] dict, boolean raw) throws Exception {
        try (Inflater z = new Inflater(raw)) {
            if (raw && dict != null) z.setDictionary(dict);
            z.setInput(packed);
            byte[] out = new byte[8192];
            int at = 0;
            while (!z.finished()) {
                int n = z.inflate(out);
                if (at + n > plain.length) throw new AssertionError("expanded size");
                for (int i = 0; i < n; i++) if (plain[at + i] != out[i]) throw new AssertionError("decoded byte");
                at += n;
                if (z.needsDictionary()) z.setDictionary(dict);
                else if (n == 0 && !z.finished()) throw new AssertionError("decoder stalled");
            }
            if (at != plain.length || z.getRemaining() != 0) throw new AssertionError("decoded counts");
        }
    }

    static void record(Deflater d, byte[] plain, byte[] packed, byte[] dict, boolean raw) throws Exception {
        if (!d.finished() || !d.needsInput() || d.getBytesRead() != plain.length || d.getBytesWritten() != packed.length
                || d.getTotalIn() != (int) plain.length || d.getTotalOut() != packed.length) {
            throw new AssertionError("encoder counts/state");
        }
        Adler32 adler = new Adler32(); adler.update(plain);
        if (!raw && d.getAdler() != (int) adler.getValue()) throw new AssertionError("adler");
        decode(packed, plain, dict, raw);
        records.writeInt(raw ? 1 : 0);
        array(records, dict); array(records, plain); array(records, packed);
        streams++; bytes += plain.length; checksum.update(plain);
    }

    static int step(Deflater d, ByteArrayOutputStream packed, byte[] out, int flush) {
        long before = d.getBytesWritten();
        int n = d.deflate(out, 0, out.length, flush);
        if (n < 0 || n > out.length || n != d.getBytesWritten() - before) throw new AssertionError("call count");
        packed.write(out, 0, n);
        if (d.getBytesWritten() != packed.size()) throw new AssertionError("output total");
        return n;
    }

    static void encode(byte[] plain, byte[] dict, int level, int strategy, boolean raw, int mode, long seed) throws Exception {
        Random random = new Random(seed);
        try (Deflater d = new Deflater(level, raw)) {
            d.setStrategy(strategy);
            for (int turn = 0; turn < 2; turn++) {
                if (dict != null) d.setDictionary(dict);
                ByteArrayOutputStream packed = new ByteArrayOutputStream();
                int at = 0;
                while (at < plain.length) {
                    int piece = mode == 0 ? plain.length : 1 + random.nextInt(plain.length < 2000 ? 8 : 70000);
                    int n = Math.min(piece, plain.length - at);
                    if (turn != 0 && at > plain.length / 2) {
                        d.setLevel(9); d.setStrategy(Deflater.HUFFMAN_ONLY);
                    }
                    d.setInput(plain, at, n); at += n;
                    int flush = mode == 2 ? 2 + random.nextInt(2) : 0;
                    byte[] out = new byte[flush == 0 ? 1 + random.nextInt(plain.length < 2000 ? 8 : 8192) : 7 + random.nextInt(100)];
                    int made;
                    do { made = step(d, packed, out, flush); }
                    while (!d.needsInput() || flush != 0 && made == out.length);
                    if (d.getBytesRead() != at) throw new AssertionError("input count");
                }
                d.finish();
                byte[] out = new byte[113];
                while (!d.finished()) step(d, packed, out, 0);
                record(d, plain, packed.toByteArray(), dict, raw);
                d.reset();
                if (d.getBytesRead() != 0 || d.getBytesWritten() != 0 || d.finished() || !d.needsInput()) throw new AssertionError("reset");
            }
        }
    }
    static List<Inputs.Input> inputs() {
        List<Inputs.Input> list = new ArrayList<>(Inputs.all());
        Random r = new Random(934);
        for (int n : new int[] {1, 2, 3, 4, 257, 258, 259, 260, 261, 262, 263}) {
            byte[] same = new byte[n];
            Arrays.fill(same, (byte) 'a');
            list.add(new Inputs.Input("edge-equal-" + n, same));
        }
        // the window, the point where it slides, a stored block's limit and a full symbol buffer
        for (int n : new int[] {16383, 16384, 32505, 32506, 32507, 32767, 32768, 32769, 65273, 65274, 65275,
                65535, 65536, 65537}) {
            list.add(new Inputs.Input("edge-random-" + n, Inputs.random(r, n)));
            list.add(new Inputs.Input("edge-text-" + n, Inputs.text(r, n)));
        }
        list.add(new Inputs.Input("edge-run", new byte[300_000]));
        list.add(new Inputs.Input("edge-long-random", Inputs.random(r, 300_000)));
        list.add(new Inputs.Input("edge-long-text", Inputs.text(r, 300_000)));
        // repeats just within and just beyond what a match can reach
        for (int distance : new int[] {32505, 32506, 32507, 32768, 32769}) {
            byte[] unit = Inputs.random(r, distance);
            byte[] data = new byte[150_000];
            for (int i = 0; i < data.length; i++) data[i] = unit[i % distance];
            list.add(new Inputs.Input("edge-repeat-" + distance, data));
        }
        return list;
    }
    static void matrix(int part, int parts) throws Exception {
        int id = 0;
        List<Inputs.Input> inputs = inputs();
        for (int i = 0; i < inputs.size(); i++) {
            byte[] plain = inputs.get(i).data();
            for (int level = -1; level <= 9; level++) for (int strategy = 0; strategy <= 2; strategy++) {
                for (boolean raw : new boolean[] {false, true}) for (boolean dict : new boolean[] {false, true}) {
                    int number = id++;
                    if (number % parts != part) continue;
                    for (int mode = 0; mode < 3; mode++) encode(plain, dict ? Inputs.dictionary(i, plain) : null,
                            level, strategy, raw, mode, number);
                }
            }
        }
    }

    static void tail(int part, int parts) throws Exception {
        Random r = new Random(934);
        int id = 0;
        for (int size : new int[] {2, 4, 300, 20000, 32768, 65536, 100000}) {
            byte[] prefix = Inputs.random(r, size);
            for (int distance : new int[] {1, 2, 3, 257, 32506, 32768}) {
                if (distance > size || id++ % parts != part) continue;
                byte[] plain = Arrays.copyOf(prefix, size + 4000);
                for (int i = size; i < plain.length; i++) plain[i] = plain[i - distance];
                for (int target : new int[] {1, 3, 6, 9}) try (Deflater d = new Deflater(0, true)) {
                    ByteArrayOutputStream packed = new ByteArrayOutputStream();
                    byte[] out = new byte[113];
                    d.setInput(plain, 0, size);
                    int n;
                    do { n = step(d, packed, out, Deflater.SYNC_FLUSH); } while (!d.needsInput() || n == out.length);
                    d.setLevel(target); d.setInput(plain, size, plain.length - size);
                    while (!d.needsInput()) step(d, packed, out, 0);
                    d.finish(); while (!d.finished()) step(d, packed, out, 0);
                    record(d, plain, packed.toByteArray(), null, true);
                }
            }
        }
    }

    static void reframe() throws Exception {
        for (int level : new int[] {0, 1, 6, 9}) try (Deflater d = new Deflater(level)) {
            ByteBuffer input = ByteBuffer.allocate(70000); input.limit(0); d.setInput(input);
            ByteArrayOutputStream plain = new ByteArrayOutputStream(), packed = new ByteArrayOutputStream();
            Random r = new Random(934);
            byte[] out = new byte[79];
            for (int turn = 0; turn < 40; turn++) {
                byte[] next = Inputs.random(r, r.nextInt(70000));
                input.clear(); input.put(next); input.flip(); plain.write(next);
                while (!d.needsInput()) step(d, packed, out, 0);
                if (input.hasRemaining() || d.getBytesRead() != plain.size()) throw new AssertionError("reframe");
                if (turn % 7 == 0) d.setLevel(turn % 10);
            }
            d.finish(); while (!d.finished()) step(d, packed, out, 0);
            record(d, plain.toByteArray(), packed.toByteArray(), null, false);
        }
    }

    interface Action { void run(); }

    static void observe(String name, Action action) {
        String result = "ok";
        try { action.run(); }
        catch (RuntimeException | InternalError e) { result = e.getClass().getName() + ":" + e.getMessage(); }
        observations.update((name + "=" + result).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    static void sample(Deflater d) {
        // Sample after fixed generous-buffer calls, never at a compressed-size-dependent point.
        String state = d.finished() + " " + d.needsInput() + " " + d.getBytesRead() + " " + d.getAdler();
        observations.update(state.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    // Each tape also starts after a discarded partial stream. Its output is never recorded.
    static void resetPrelude(long seed) throws Exception {
        int level = (int) Math.floorMod(seed, 11) - 1;
        int strategy = (int) Math.floorMod(seed / 11, 3);
        int state = (int) Math.floorMod(seed / 33, 11);
        boolean raw = (seed & 1) != 0;
        byte[] room = new byte[65536], before = new byte[4096], after = new byte[256];
        try (Deflater d = new Deflater(level, raw)) {
            d.setStrategy(strategy); d.deflate(new byte[0]);
            if (state == 1) d.setInput(before);
            else if (state >= 2 && state <= 6) {
                d.setInput(before, 0, state == 2 ? 2048 : before.length);
                int flush = state == 4 ? 2 : state == 5 ? 3 : 0;
                d.deflate(room, 0, state == 6 ? 1 : room.length, flush);
            } else if (state == 7) { d.setLevel(0); d.setStrategy(1); }
            else if (state == 8) d.setDictionary(before);
            else if (state >= 9) {
                d.setInput(before); d.finish();
                while (!d.finished()) d.deflate(room);
                if (state == 9) {
                    d.setLevel(level == 0 ? 9 : 0); d.setStrategy(2);
                    boolean failed = false;
                    try { d.deflate(room); } catch (InternalError expected) { failed = true; }
                    if (!failed) throw new AssertionError("completed parameter change succeeded");
                }
            }
            d.reset(); d.setInput(after); d.finish();
            ByteArrayOutputStream packed = new ByteArrayOutputStream();
            while (!d.finished()) step(d, packed, room, 0);
            record(d, after, packed.toByteArray(), null, raw);
        }
    }

    static void random(int count, long seed) throws Exception {
        // Keep one unfinished level-1 NO_FLUSH predecessor in every batch.
        resetPrelude(101);
        for (int number = 0; number < count; number++) {
            resetPrelude(seed + number);
            Random r = new Random(seed + number);
            byte[] plain = switch ((int) Math.floorMod(seed + number, 4)) {
                case 0 -> Inputs.random(r, r.nextInt(200000));
                case 1 -> Inputs.text(r, r.nextInt(200000));
                case 2 -> Inputs.repetitive(r, r.nextInt(200000));
                default -> Inputs.mixed(r, r.nextInt(200000));
            };
            int level = r.nextInt(11) - 1, strategy = r.nextInt(3);
            boolean raw = r.nextBoolean();
            byte[] dict = r.nextBoolean() ? Inputs.dictionary((int) Math.floorMod(seed + number, Integer.MAX_VALUE), plain) : null;
            try (Deflater d = new Deflater(level, raw)) {
                d.setStrategy(strategy);
                if (dict != null) d.setDictionary(ByteBuffer.wrap(dict).asReadOnlyBuffer());
                ByteArrayOutputStream packed = new ByteArrayOutputStream();
                byte[] generous = new byte[262144];
                boolean finishEarly = r.nextBoolean();
                for (int at = 0; at < plain.length;) {
                    int n = Math.min(40000, plain.length - at);
                    int inputKind = r.nextInt(3), nextLevel = r.nextInt(11) - 1, nextStrategy = r.nextInt(3);
                    int smallCalls = r.nextInt(5), barrier = 2 + r.nextInt(2);
                    if (inputKind == 0) d.setInput(plain, at, n);
                    else {
                        ByteBuffer input = ByteBuffer.wrap(plain, at, n).slice();
                        d.setInput(inputKind == 2 ? input.asReadOnlyBuffer() : input);
                    }
                    d.setLevel(nextLevel); d.setStrategy(nextStrategy);
                    at += n;
                    if (at == plain.length && finishEarly) d.finish();
                    // Every call, size and flush is chosen from the seed, not from a return value.
                    for (int call = 0; call < smallCalls; call++) {
                        int size = new int[] {0, 1, 5, 6, 7, 127}[r.nextInt(6)];
                        int flush = new int[] {0, 2, 3}[r.nextInt(3)];
                        step(d, packed, new byte[size], flush);
                    }
                    // A fixed barrier gives both encoders enough room; it has no data-dependent loop.
                    for (int call = 0; call < 4; call++) step(d, packed, generous, barrier);
                    if (!d.needsInput() || d.getBytesRead() != at) throw new AssertionError("fixed input barrier");
                    sample(d);
                    observe("empty dictionary", () -> d.setDictionary(new byte[0]));
                    observe("bad level", () -> d.setLevel(-2));
                    observe("bad strategy", () -> d.setStrategy(-1));
                    observe("bad flush", () -> d.deflate(generous, 0, generous.length, 1));
                    observe("dictionary range", () -> d.setDictionary(plain, -1, 1));
                }
                d.finish();
                for (int call = 0; call < 4; call++) step(d, packed, generous, 0);
                record(d, plain, packed.toByteArray(), dict, raw); sample(d);
                for (int change = 0; change < 5; change++) {
                    int next = r.nextInt(11) - 1, target = r.nextInt(3);
                    observe("finished level", () -> d.setLevel(next));
                    observe("finished strategy", () -> d.setStrategy(target));
                    observe("finished parameters", () -> d.deflate(generous));
                    sample(d);
                }
                d.reset(); sample(d);
                byte[] second = Arrays.copyOf(plain, Math.min(plain.length, 2048));
                d.setInput(second); d.finish(); packed.reset();
                for (int call = 0; call < 4; call++) step(d, packed, generous, 0);
                record(d, second, packed.toByteArray(), null, raw); sample(d);
                d.end();
                observe("ended adler", d::getAdler);
                observe("ended reset", d::reset);
                observe("ended dictionary", () -> d.setDictionary(plain));
                observe("ended deflate", () -> d.deflate(generous));
                observe("ended input", () -> d.setInput(plain));
                observe("ended finish", d::finish);
                observe("ended close", d::close);
                observations.update((d.needsInput() + " " + d.finished()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        }
    }

    static void huge() throws Exception {
        long wanted = 2100L << 20;
        records.writeInt(2); records.writeLong(wanted);
        byte[] input = new byte[1 << 20], out = new byte[65536];
        long written = 0;
        try (Deflater d = new Deflater(0, true)) {
            for (long at = 0; at < wanted; at += input.length) {
                for (int i = 0; i < input.length; i++) input[i] = (byte) ((at + i) % 251);
                d.setInput(input);
                while (!d.needsInput()) {
                    int n = d.deflate(out);
                    if (n != 0) { records.writeInt(n); records.write(out, 0, n); written += n; }
                }
            }
            d.finish();
            while (!d.finished()) { int n = d.deflate(out); if (n != 0) { records.writeInt(n); records.write(out, 0, n); written += n; } }
            records.writeInt(-1);
            if (d.getBytesRead() != wanted || d.getTotalIn() != (int) wanted || d.getTotalOut() != (int) written || d.getBytesWritten() != written) throw new AssertionError("large totals");
        }
        bytes += wanted; streams++;
    }

    static void readHuge(DataInputStream in) throws Exception {
        long wanted = in.readLong(), at = 0;
        try (Inflater z = new Inflater(true)) {
            byte[] out = new byte[65536];
            for (int size; (size = in.readInt()) != -1;) {
                byte[] packed = new byte[size]; in.readFully(packed); z.setInput(packed);
                while (!z.needsInput() && !z.finished()) {
                    int n = z.inflate(out);
                    for (int i = 0; i < n; i++) if (out[i] != (byte) ((at + i) % 251)) throw new AssertionError("large byte");
                    at += n;
                    if (n == 0 && !z.needsInput() && !z.finished()) throw new AssertionError("large read stalled");
                }
            }
            if (!z.finished() || at != wanted || z.getRemaining() != 0) throw new AssertionError("large read totals");
        }
        bytes += wanted; streams++;
    }

    static void read(String path) throws Exception {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(path)))) {
            for (int kind; (kind = in.readInt()) != -1;) {
                if (kind == 2) { readHuge(in); continue; }
                if (kind != 0 && kind != 1) throw new AssertionError("record kind");
                byte[] dict = array(in), plain = array(in), packed = array(in);
                decode(packed, plain, dict, kind == 1);
                streams++; bytes += plain.length; checksum.update(plain);
            }
            observed = in.readLong();
            if (in.read() != -1) throw new AssertionError("trailing records");
        }
    }

    public static void main(String[] args) throws Exception {
        if (args[0].equals("read")) read(args[1]);
        else try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(args[1])))) {
            records = out;
            switch (args[0]) {
                case "matrix" -> { matrix(Integer.parseInt(args[2]), Integer.parseInt(args[3])); tail(Integer.parseInt(args[2]), Integer.parseInt(args[3])); if (args[2].equals("0")) reframe(); }
                case "tail" -> tail(Integer.parseInt(args[2]), Integer.parseInt(args[3]));
                case "reframe" -> reframe();
                case "random" -> random(Integer.parseInt(args[2]), Long.parseLong(args[3]));
                case "case" -> random(1, Long.parseLong(args[2]));
                case "huge" -> huge();
                default -> throw new IllegalArgumentException(args[0]);
            }
            records.writeInt(-1);
            observed = observations.getValue();
            records.writeLong(observed);
        }
        System.out.println("streams " + streams + " input " + bytes + " crc " + checksum.getValue() + " observations " + observed);
    }
}
