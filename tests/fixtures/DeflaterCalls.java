import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * What each method of Deflater gives and throws, in usual and unusual orders, and the bytes it
 * makes over levels, strategies, wrappers, inputs and flushes. Whole streams are read back.
 */
public class DeflaterCalls {
    static final byte[] TEXT = "hello hello hello hello hello".getBytes();

    interface Call {
        Object run() throws Exception;
    }

    static void call(String name, Deflater d, Call c) {
        String result;
        try {
            result = String.valueOf(c.run());
        } catch (NullPointerException e) {
            result = "NullPointerException";
        } catch (Exception | InternalError e) {
            result = e.getClass().getName() + ": " + e.getMessage();
        }
        System.out.println(name + " -> " + result + " | " + state(d));
    }

    @SuppressWarnings("deprecation")
    static String state(Deflater d) {
        String s = "needsInput " + d.needsInput() + " finished " + d.finished();
        try {
            return s + " adler " + d.getAdler() + " in " + d.getBytesRead() + "/" + d.getTotalIn();
        } catch (IllegalStateException e) {
            return s + " (" + e.getMessage() + ")";
        }
    }

    static String deflate(Deflater d, int size, int flush) {
        byte[] out = new byte[size];
        long before = d.getBytesWritten();
        int n = d.deflate(out, 0, size, flush);
        if (n < 0 || n > size || n != d.getBytesWritten() - before) throw new AssertionError("output count");
        return "count agrees";
    }

    static void step(Deflater d, int size, int flush) {
        call("deflate(" + size + ", " + flush + ")", d, () -> deflate(d, size, flush));
    }

    static long sum(byte[] b) {
        for (boolean raw : new boolean[] {false, true}) {
            try (Inflater z = new Inflater(raw)) {
                z.setInput(b);
                CRC32 c = new CRC32();
                byte[] bytes = new byte[8192];
                while (!z.finished() && !z.needsInput()) {
                    int n = z.inflate(bytes);
                    c.update(bytes, 0, n);
                    if (n == 0 && !z.finished() && !z.needsInput()) throw new AssertionError("readback stalled");
                }
                if (!z.finished() || z.getRemaining() != 0) throw new AssertionError("incomplete readback");
                return c.getValue();
            } catch (DataFormatException e) {
                if (raw) throw new AssertionError(e);
            }
        }
        throw new AssertionError("invalid encoding");
    }

    static int seed = 1;

    static int random(int bound) {
        seed = seed * 1103515245 + 12345;
        return (int) ((seed & 0xffffffffL) * bound >>> 32);
    }

    static byte[] noise(int n) {
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) b[i] = (byte) random(256);
        return b;
    }

    static byte[] words(int n) {
        String[] words = {"the ", "of ", "and ", "compression ", "window ", "literal ", "distance ", "block ", ".\n"};
        StringBuilder s = new StringBuilder();
        while (s.length() < n) s.append(words[random(words.length)]);
        return Arrays.copyOf(s.toString().getBytes(), n);
    }

    static byte[] repeat(byte[] unit, int n) {
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) b[i] = unit[i % unit.length];
        return b;
    }

    static void arguments() {
        System.out.println("== arguments");
        Deflater d = new Deflater();
        call("level 10", d, () -> new Deflater(10));
        call("level -2", d, () -> new Deflater(-2, true));
        call("setLevel 10", d, () -> {
            d.setLevel(10);
            return "";
        });
        call("setLevel -2", d, () -> {
            d.setLevel(-2);
            return "";
        });
        call("setStrategy 3", d, () -> {
            d.setStrategy(3);
            return "";
        });
        call("setStrategy -1", d, () -> {
            d.setStrategy(-1);
            return "";
        });
        for (int flush : new int[] {-1, 1, 4, 5}) {
            call("flush " + flush, d, () -> d.deflate(new byte[10], 0, 10, flush));
            call("flush " + flush + " buffer", d, () -> d.deflate(ByteBuffer.allocate(10), flush));
        }
        call("input null", d, () -> {
            d.setInput((byte[]) null);
            return "";
        });
        call("input buffer null", d, () -> {
            d.setInput((ByteBuffer) null);
            return "";
        });
        call("input range", d, () -> {
            d.setInput(TEXT, -1, 2);
            return "";
        });
        call("dictionary null", d, () -> {
            d.setDictionary((byte[]) null);
            return "";
        });
        call("dictionary buffer null", d, () -> {
            d.setDictionary((ByteBuffer) null);
            return "";
        });
        call("dictionary range", d, () -> {
            d.setDictionary(TEXT, 20, 20);
            return "";
        });
        call("output null", d, () -> d.deflate((byte[]) null));
        call("output buffer null", d, () -> d.deflate((ByteBuffer) null));
        call("output range", d, () -> d.deflate(new byte[3], 2, 2, 9));
        call("output read only", d, () -> d.deflate(ByteBuffer.allocate(3).asReadOnlyBuffer(), 9));
    }

    static void settings() {
        System.out.println("== settings changed on the way");
        Deflater d = new Deflater();
        step(d, 100, Deflater.NO_FLUSH);
        step(d, 100, Deflater.SYNC_FLUSH);
        step(d, 100, Deflater.SYNC_FLUSH);
        step(d, 100, Deflater.FULL_FLUSH);
        d.reset();
        d.setInput(TEXT);
        step(d, 100, Deflater.NO_FLUSH);
        d.setLevel(6);      // not the stored default, so the next call applies it and no more
        step(d, 100, Deflater.SYNC_FLUSH);
        step(d, 100, Deflater.SYNC_FLUSH);
        for (int level : new int[] {1, 5, 0, 9}) {
            d.setInput(TEXT);
            step(d, 100, Deflater.NO_FLUSH);
            d.setLevel(level);
            d.setInput(TEXT);
            step(d, 1, Deflater.NO_FLUSH);
            step(d, 1, Deflater.NO_FLUSH);
            step(d, 100, Deflater.NO_FLUSH);
            step(d, 100, Deflater.SYNC_FLUSH);
        }
        for (int strategy : new int[] {Deflater.HUFFMAN_ONLY, Deflater.FILTERED, Deflater.DEFAULT_STRATEGY}) {
            d.setInput(TEXT);
            step(d, 100, Deflater.NO_FLUSH);
            d.setStrategy(strategy);
            step(d, 0, Deflater.NO_FLUSH);
            step(d, 100, Deflater.SYNC_FLUSH);
            step(d, 100, Deflater.SYNC_FLUSH);
        }
        d.setStrategy(Deflater.FILTERED);
        d.setStrategy(Deflater.DEFAULT_STRATEGY);   // back again, and still to be applied
        d.setInput(TEXT);
        step(d, 100, Deflater.SYNC_FLUSH);
        step(d, 100, Deflater.SYNC_FLUSH);

        Deflater early = new Deflater();
        early.setLevel(0);
        early.setInput(TEXT);
        early.finish();
        step(early, 100, Deflater.NO_FLUSH);
        step(early, 100, Deflater.NO_FLUSH);
        early.setLevel(1);
        early.reset();      // the change outlives the reset
        early.setInput(TEXT);
        early.finish();
        step(early, 100, Deflater.NO_FLUSH);
        step(early, 100, Deflater.NO_FLUSH);

        Deflater late = new Deflater();
        late.setInput(TEXT);
        late.finish();
        step(late, 5, Deflater.NO_FLUSH);
        late.setLevel(5);   // the same way of matching: applied
        step(late, 3, Deflater.NO_FLUSH);
        late.setLevel(1);   // another way: zlib refuses, for good
        step(late, 100, Deflater.NO_FLUSH);
        step(late, 100, Deflater.NO_FLUSH);
        late.reset();
        step(late, 100, Deflater.NO_FLUSH);
    }

    static void finishing() {
        System.out.println("== finishing");
        Deflater d = new Deflater();
        d.setInput(TEXT);
        d.finish();
        step(d, 100, Deflater.SYNC_FLUSH);
        step(d, 100, Deflater.SYNC_FLUSH);
        step(d, 100, Deflater.NO_FLUSH);
        d.setInput(TEXT);
        step(d, 100, Deflater.NO_FLUSH);
        call("dictionary after the end", d, () -> {
            d.setDictionary(TEXT);
            return "";
        });
        d.reset();
        d.setInput(TEXT);
        step(d, 100, Deflater.NO_FLUSH);
        Deflater part = new Deflater();
        part.finish();
        step(part, 3, Deflater.NO_FLUSH);
        part.setInput(TEXT);
        step(part, 100, Deflater.NO_FLUSH);
        step(part, 100, Deflater.NO_FLUSH);
        Deflater empty = new Deflater(9, true);
        empty.finish();
        step(empty, 0, Deflater.NO_FLUSH);
        step(empty, 100, Deflater.FULL_FLUSH);
        Deflater same = new Deflater(6, true);
        byte[] shared = Arrays.copyOf(TEXT, 100);
        same.setInput(shared, 0, TEXT.length);
        same.finish();
        call("input and output in one array", same,
                () -> { int n = same.deflate(shared); check(Arrays.copyOf(shared, n), true, null, TEXT); return "read back"; });
        Deflater live = new Deflater();
        byte[] changing = "abcabcabcabc".getBytes();
        live.setInput(changing);
        changing[0] = 'z';
        live.finish();
        step(live, 100, Deflater.NO_FLUSH);
    }

    static void dictionaries() {
        System.out.println("== dictionaries");
        for (boolean nowrap : new boolean[] {false, true}) {
            Deflater d = new Deflater(6, nowrap);
            call("empty", d, () -> {
                d.setDictionary(new byte[0]);
                return "";
            });
            call("one", d, () -> {
                d.setDictionary(TEXT, 0, 11);
                return "";
            });
            call("another", d, () -> {
                d.setDictionary(TEXT);
                return "";
            });
            d.setInput(TEXT);
            d.finish();
            step(d, 100, Deflater.NO_FLUSH);
            d.reset();
            d.setInput(TEXT);
            step(d, 100, Deflater.NO_FLUSH);
            call("with input taken", d, () -> {
                d.setDictionary(TEXT);
                return "";
            });
            step(d, 100, Deflater.SYNC_FLUSH);
            call("after a flush", d, () -> {
                d.setDictionary(TEXT);
                return "";
            });
            d.setInput(TEXT);
            step(d, 100, Deflater.SYNC_FLUSH);
        }
        byte[] large = words(70_000);
        for (boolean nowrap : new boolean[] {false, true}) {
            Deflater d = new Deflater(9, nowrap);
            d.setDictionary(large);
            d.setInput(large, 100, 2000);
            d.finish();
            byte[] out = new byte[3000];
            int n = d.deflate(out);
            check(Arrays.copyOf(out, n), nowrap, large, Arrays.copyOfRange(large, 100, 2100));
            System.out.println("large dictionary " + nowrap + " " + d.getBytesRead() + " " + d.getAdler());
            call("buffers", d, () -> {
                d.reset();
                ByteBuffer heap = ByteBuffer.wrap(large, 3, 5000);
                d.setDictionary(heap);
                ByteBuffer sliced = ByteBuffer.wrap(large, 11, 40_000).slice().position(2);
                d.setDictionary(sliced);
                ByteBuffer readOnly = ByteBuffer.wrap(large, 9, 400).asReadOnlyBuffer();
                d.setDictionary(readOnly);
                return heap.position() + " " + sliced.position() + " " + readOnly.position();
            });
        }
    }

    static void buffers() {
        System.out.println("== buffers");
        Deflater d = new Deflater();
        ByteBuffer heap = ByteBuffer.wrap(TEXT);
        d.setInput(heap);
        step(d, 100, Deflater.NO_FLUSH);
        System.out.println("position " + heap.position());
        heap.position(0);
        step(d, 100, Deflater.SYNC_FLUSH);
        heap.position(5);
        System.out.println("needsInput " + d.needsInput());
        d.reset();
        System.out.println("after reset " + d.needsInput() + " " + heap.position());
        byte[] data = words(100_000);
        for (int in = 0; in < 3; in++) {
            for (int out = 0; out < 3; out++) {
                ByteBuffer from = switch (in) {
                    case 0 -> ByteBuffer.wrap(data, 7, data.length - 7).slice();
                    case 1 -> ByteBuffer.wrap(data.clone()).position(7);
                    default -> ByteBuffer.wrap(data).position(7).asReadOnlyBuffer();
                };
                for (int level : new int[] {0, 6}) {
                    ByteBuffer to = switch (out) {
                        case 0 -> ByteBuffer.allocate(120_000).position(3);
                        case 1 -> ByteBuffer.allocate(120_000).position(3);
                        default -> ByteBuffer.wrap(new byte[120_010], 10, 120_000).slice().position(3);
                    };
                    from.position(in == 0 ? 0 : 7);
                    Deflater z = new Deflater(level);
                    z.setInput(from);
                    while (!z.needsInput()) {
                        to.limit(Math.min(to.capacity(), to.position() + 1 + random(40_000)));
                        z.deflate(to);
                    }
                    z.finish();
                    to.limit(to.capacity());
                    z.deflate(to, Deflater.FULL_FLUSH);
                    byte[] made = new byte[to.position() - 3];
                    to.get(3, made);
                    System.out.println("in " + in + " out " + out + " level " + level + " "
                            + from.position() + " " + z.finished() + " " + (z.getBytesWritten() == made.length));
                    check(made, false, null, Arrays.copyOfRange(data, 7, data.length));
                }
            }
        }
        Deflater same = new Deflater(6, true);
        ByteBuffer one = ByteBuffer.allocate(100);
        same.setInput(one);
        same.finish();
        call("one buffer for both", same, () -> {
            byte[] original = one.array().clone();
            int n = same.deflate(one);
            check(Arrays.copyOf(one.array(), n), true, null, original);
            return same.finished() && same.getBytesRead() == original.length;
        });
    }

    static void ended() {
        System.out.println("== ended");
        Deflater d = new Deflater();
        d.setInput(TEXT);
        d.finish();
        step(d, 100, Deflater.NO_FLUSH);
        d.end();
        d.end();
        System.out.println(state(d));
        call("setInput", d, () -> {
            d.setInput(TEXT);
            return "";
        });
        d.close();
        System.out.println(state(d));
        call("setInput buffer", d, () -> {
            d.setInput(ByteBuffer.wrap(TEXT));
            return "";
        });
        call("finish", d, () -> {
            d.finish();
            return "";
        });
        call("setLevel", d, () -> {
            d.setLevel(1);
            return "";
        });
        call("setLevel bad", d, () -> {
            d.setLevel(11);
            return "";
        });
        call("setStrategy", d, () -> {
            d.setStrategy(1);
            return "";
        });
        call("setDictionary", d, () -> {
            d.setDictionary(TEXT);
            return "";
        });
        call("setDictionary buffer", d, () -> {
            d.setDictionary(ByteBuffer.wrap(TEXT));
            return "";
        });
        call("deflate", d, () -> d.deflate(new byte[3]));
        call("deflate bad flush", d, () -> d.deflate(new byte[3], 0, 3, 9));
        call("deflate buffer", d, () -> d.deflate(ByteBuffer.allocate(3)));
        call("getAdler", d, d::getAdler);
        call("getBytesRead", d, d::getBytesRead);
        call("getBytesWritten", d, d::getBytesWritten);
        call("reset", d, () -> {
            d.reset();
            return "";
        });
    }

    /** Which methods call which, as a subclass sees it. */
    static void overrides() {
        System.out.println("== overrides");
        Deflater d = new Deflater() {
            @Override
            public void setInput(byte[] b, int off, int len) {
                System.out.print(" setInput3");
                super.setInput(b, off, len);
            }

            @Override
            public void setDictionary(byte[] b, int off, int len) {
                System.out.print(" setDictionary3");
                super.setDictionary(b, off, len);
            }

            @Override
            public int deflate(byte[] b, int off, int len, int flush) {
                System.out.print(" deflate4");
                return super.deflate(b, off, len, flush);
            }

            @Override
            public int deflate(ByteBuffer b, int flush) {
                System.out.print(" deflateBuffer2");
                return super.deflate(b, flush);
            }

            @Override
            public long getBytesRead() {
                System.out.print(" getBytesRead");
                return super.getBytesRead();
            }

            @Override
            public long getBytesWritten() {
                System.out.print(" getBytesWritten");
                return super.getBytesWritten();
            }

            @Override
            public void end() {
                System.out.print(" end");
                super.end();
            }
        };
        d.setDictionary(TEXT);
        d.setInput(TEXT);
        d.deflate(new byte[20]);
        d.deflate(new byte[20], 0, 20);
        d.deflate(ByteBuffer.allocate(20));
        d.getTotalIn();
        d.getTotalOut();
        d.close();
        System.out.println();
    }

    static void check(byte[] packed, boolean nowrap, byte[] dictionary, byte[] data) {
        try (Inflater z = new Inflater(nowrap)) {
            if (nowrap && dictionary != null) z.setDictionary(dictionary);
            z.setInput(packed);
            byte[] out = new byte[data.length + 1];
            int n = z.inflate(out);
            if (z.needsDictionary()) {
                z.setDictionary(dictionary);
                n = z.inflate(out);
            }
            if (!z.finished() || z.getRemaining() != 0 || !Arrays.equals(out, 0, n, data, 0, data.length)) {
                throw new AssertionError("DID NOT READ BACK: " + n + " of " + data.length);
            }
        } catch (DataFormatException e) {
            throw new AssertionError(e);
        }
    }

    /** Compresses data whole or in pieces, and returns what came out after reading it back. */
    static byte[] compress(Deflater d, boolean nowrap, byte[] data, int piece, int room, int flushEvery) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[room];
        int fed = 0;
        for (int i = 1; fed < data.length; i++) {
            int n = Math.min(piece, data.length - fed);
            d.setInput(data, fed, n);
            fed += n;
            int flush = flushEvery > 0 && i % flushEvery == 0 ? 2 + i / flushEvery % 2 : Deflater.NO_FLUSH;
            int made;
            do {
                made = d.deflate(buf, 0, room, flush);
                out.write(buf, 0, made);
            } while (!d.needsInput() || flush != Deflater.NO_FLUSH && made == room);
        }
        d.finish();
        while (!d.finished()) {
            int made = d.deflate(buf);
            out.write(buf, 0, made);
        }
        if (d.getBytesRead() != data.length || d.getBytesWritten() != out.size()) {
            throw new AssertionError("COUNTS " + d.getBytesRead() + " " + d.getBytesWritten());
        }
        System.out.print(" " + d.getBytesRead() + " " + d.needsInput() + " " + d.finished());
        return out.toByteArray();
    }

    static void matrix() {
        System.out.println("== levels and strategies");
        byte[] unit = noise(32_768);
        byte[] beyond = noise(32_769);
        byte[] same = new byte[263];
        Arrays.fill(same, (byte) 'a');
        byte[][] inputs = {
            new byte[0], {7}, Arrays.copyOf(same, 258), Arrays.copyOf(same, 259), same, words(3000), noise(40_000),
            words(70_000), repeat(unit, 80_000), repeat(beyond, 80_000), new byte[140_000],
            repeat(words(32_506), 100_000), noise(16_383), noise(16_384), words(65_274),
        };
        for (int level : new int[] {-1, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9}) {
            for (int strategy = 0; strategy <= 2; strategy++) {
                System.out.print("level " + level + " strategy " + strategy + ":");
                for (int i = 0; i < inputs.length; i++) {
                    // every input at the three ways of matching, a few at the other levels
                    if (level != 0 && level != 1 && level != 6 && level != 9 && i % 3 != 1) continue;
                    if (strategy != 0 && i % 2 != 0) continue;
                    byte[] data = inputs[i];
                    boolean nowrap = (i + level + strategy) % 2 == 0;
                    Deflater d = new Deflater(level, nowrap);
                    d.setStrategy(strategy);
                    if (strategy != 0) d.deflate(new byte[0]);
                    byte[] out = compress(d, nowrap, data, data.length + 1, 200_000, 0);
                    System.out.print(" " + sum(out));
                    check(out, nowrap, null, data);
                    d.end();
                }
                System.out.println();
            }
        }
    }

    static void pieces() {
        System.out.println("== pieces and flushes");
        byte[] data = words(5000);
        byte[] long_ = repeat(noise(900), 90_000);
        for (int level : new int[] {0, 1, 4, 6, 9}) {
            for (int[] how : new int[][] {{1, 1, 0}, {7, 64, 0}, {100, 7, 3}, {1000, 6, 1}, {5000, 1, 0}}) {
                Deflater d = new Deflater(level, how[0] % 2 == 1);
                System.out.print("level " + level + " " + Arrays.toString(how) + ":");
                byte[] out = compress(d, how[0] % 2 == 1, data, how[0], how[1], how[2]);
                System.out.println(" " + sum(out));
                check(out, how[0] % 2 == 1, null, data);
            }
            Deflater d = new Deflater(level);
            System.out.print("level " + level + " long:");
            byte[] out = compress(d, false, long_, 3333, 1000, 5);
            System.out.println(" " + sum(out));
            check(out, false, null, long_);
        }
    }

    /** Inputs made for places in the compressor that ordinary data does not reach. */
    static void corners() {
        System.out.println("== corners");
        // few letters: blocks fill with matches as well as literals
        byte[] letters = new byte[400_000];
        for (int i = 0; i < letters.length; i++) letters[i] = (byte) ('a' + random(4));
        for (int level : new int[] {1, 4, 6, 9}) {
            for (int room : new int[] {11, 100_000}) {
                Deflater d = new Deflater(level);
                System.out.print("letters " + level + " " + room + ":");
                byte[] out = compress(d, false, letters, letters.length, room, 0);
                System.out.println(" " + sum(out));
                check(out, false, null, letters);
            }
        }
        // bytes as frequent as the Fibonacci numbers, which would want codes of more than 15 bits
        ByteArrayOutputStream skewed = new ByteArrayOutputStream();
        for (int symbol = 0, a = 1, b = 1; symbol < 19; symbol++) {
            for (int i = 0; i < a; i++) skewed.write(symbol * 11);
            int next = a + b;
            a = b;
            b = next;
        }
        byte[] skew = skewed.toByteArray();
        for (int i = skew.length - 1; i > 0; i--) {
            int j = random(i + 1);
            byte t = skew[i];
            skew[i] = skew[j];
            skew[j] = t;
        }
        for (int strategy : new int[] {0, 2}) {
            Deflater d = new Deflater(9);
            d.setStrategy(strategy);
            d.deflate(new byte[0]);
            System.out.print("skewed " + strategy + ":");
            byte[] out = compress(d, false, skew, skew.length, 100_000, 0);
            System.out.println(" " + sum(out));
            check(out, false, null, skew);
        }
        // stored blocks move the window once, or more often, before a level that looks for matches
        byte[] data = repeat(noise(3000), 200_000);
        for (int stored : new int[] {20_000, 66_000, 100_000, 150_000}) {
            for (int piece : new int[] {700, 9000, 40_000}) {
                Deflater d = new Deflater(0);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[piece % 1000 == 0 ? 20 + piece / 1000 : 100_000];
                for (int at = 0; at < data.length; at += piece) {
                    if (at >= stored && at - piece < stored) d.setLevel(6);
                    d.setInput(data, at, Math.min(piece, data.length - at));
                    do {
                        out.write(buf, 0, d.deflate(buf));
                    } while (!d.needsInput());
                }
                d.finish();
                while (!d.finished()) out.write(buf, 0, d.deflate(buf));
                byte[] made = out.toByteArray();
                System.out.println("stored " + stored + " " + piece + ": " + d.getBytesRead() + " " + sum(made));
                check(made, false, null, data);
            }
        }
        // a match that reaches back over a stored stretch needs the hash to have followed the window
        byte[] early = noise(62_000);
        for (int stretch : new int[] {100, 5000, 20_000, 70_000}) {
            Deflater d = new Deflater(6);
            byte[] buf = new byte[200_000];
            d.setInput(early);
            int n = d.deflate(buf, 0, buf.length, Deflater.SYNC_FLUSH);
            d.setLevel(0);
            n += d.deflate(buf, n, buf.length - n);
            d.setInput(noise(stretch));
            n += d.deflate(buf, n, buf.length - n, Deflater.SYNC_FLUSH);
            d.setLevel(6);
            n += d.deflate(buf, n, buf.length - n);
            d.setInput(early, early.length - 3000, 3000);
            d.finish();
            n += d.deflate(buf, n, buf.length - n);
            System.out.println("over " + stretch + " stored: " + d.getBytesRead() + " " + sum(Arrays.copyOf(buf, n)));
        }
        // a byte at a time after a flush, so the last positions wait to be indexed
        byte[] single = "abcabcabcabcabc".getBytes();
        for (int level : new int[] {1, 6}) {
            Deflater d = new Deflater(level);
            byte[] buf = new byte[500];
            int n = 0;
            for (int at = 0; at < single.length; at++) {
                d.setInput(single, at, 1);
                n += d.deflate(buf, n, buf.length - n, at % 2 == 0 ? Deflater.SYNC_FLUSH : Deflater.NO_FLUSH);
            }
            d.finish();
            n += d.deflate(buf, n, buf.length - n);
            System.out.println("single bytes " + level + ": " + d.getBytesRead() + " " + sum(Arrays.copyOf(buf, n)));
            check(Arrays.copyOf(buf, n), false, null, single);
        }
        // input that ends just short of the window's end, a few bytes at a time
        byte[] edge = words(66_000);
        for (int start : new int[] {65_000, 65_200, 65_400}) {
            Deflater d = new Deflater(6);
            d.setInput(edge, 0, start);
            byte[] buf = new byte[70_000];
            int n = d.deflate(buf, 0, buf.length, Deflater.SYNC_FLUSH);
            for (int at = start; at < 65_600; at += 97) {
                d.setInput(edge, at, 97);
                n += d.deflate(buf, n, buf.length - n, Deflater.SYNC_FLUSH);
            }
            d.finish();
            while (!d.finished()) n += d.deflate(buf, n, buf.length - n);
            check(Arrays.copyOf(buf, n), false, null, Arrays.copyOf(edge, (int) d.getBytesRead()));
            System.out.println("window end " + start + ": " + d.getBytesRead() + " " + sum(Arrays.copyOf(buf, n)));
        }
    }

    /** Gives one piece of input, with room for all of it, so a stored block is copied straight out. */
    static void feed(Deflater d, ByteArrayOutputStream out, byte[] data, int off, int len, int flush) {
        d.setInput(data, off, len);
        byte[] buf = new byte[len + 1000];
        int n;
        do {
            n = d.deflate(buf, 0, buf.length, flush);
            out.write(buf, 0, n);
        } while (!d.needsInput() || flush != Deflater.NO_FLUSH && n == buf.length);
    }

    /**
     * Stored input that the output takes directly, another level applied by a call without input,
     * then input that repeats the history at a distance, or for distance 0 all that is in reach.
     * A match is wrong or missed if the compressor's copy of the history is not exact.
     * tests/deflate-compare's tail mode walks many more of these.
     */
    static void storedThenMatched(int prefix, int[] copies, int flush) {
        int total = prefix;
        for (int n : copies) total += n;
        byte[] data = noise(total);
        int last = copies[copies.length - 1];
        CRC32 all = new CRC32();
        int turn = 0;
        for (int distance : new int[] {0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 2, 3, last, total - prefix, 32_509, 32_510}) {
            if (distance > Math.min(total, 32_510)) continue;
            int level = new int[] {1, 2, 4, 6, 9}[turn % 5];
            int strategy = turn++ % 3;
            byte[] probe = distance == 0 ? Arrays.copyOfRange(data, total - Math.min(total, 32_500), total)
                    : new byte[40];
            for (int i = 0; distance != 0 && i < probe.length; i++) probe[i] = data[total - distance + i % distance];
            boolean nowrap = turn % 2 == 0;
            Deflater d = new Deflater(prefix > 0 ? 6 : 0, nowrap);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (prefix > 0) {
                feed(d, out, data, 0, prefix, Deflater.SYNC_FLUSH);
                d.setLevel(0);
                out.write(new byte[0], 0, d.deflate(new byte[100]));
            }
            int at = prefix;
            for (int n : copies) {
                feed(d, out, data, at, n, flush);
                at += n;
            }
            d.setLevel(level);
            d.setStrategy(distance == 0 ? strategy : 0);
            byte[] held = new byte[100_000];
            out.write(held, 0, d.deflate(held));
            feed(d, out, probe, 0, probe.length, Deflater.NO_FLUSH);
            d.finish();
            while (!d.finished()) out.write(held, 0, d.deflate(held));
            byte[] made = out.toByteArray();
            byte[] whole = Arrays.copyOf(data, total + probe.length);
            System.arraycopy(probe, 0, whole, total, probe.length);
            check(made, nowrap, null, whole);
            try (Inflater decoder = new Inflater(nowrap)) {
                decoder.setInput(made);
                byte[] actual = new byte[whole.length + 1];
                int count = decoder.inflate(actual);
                if (!decoder.finished() || count != whole.length) throw new AssertionError("stored readback");
                all.update(actual, 0, count);
            } catch (DataFormatException e) { throw new AssertionError(e); }
            d.end();
        }
        System.out.println(prefix + " " + Arrays.toString(copies) + " flush " + flush + ": " + turn + " streams "
                + all.getValue());
    }

    static void stored() {
        System.out.println("== stored input, then another level");
        int[][] copies = {{2}, {4}, {1, 1, 1}, {100, 100, 100}, {32_768}, {100_000}, {20_000, 20_000, 30_000}};
        for (int[] c : copies) storedThenMatched(0, c, Deflater.SYNC_FLUSH);
        storedThenMatched(0, new int[] {40_000, 100}, Deflater.NO_FLUSH);
        storedThenMatched(1000, new int[] {300, 300}, Deflater.SYNC_FLUSH);
        storedThenMatched(40_000, new int[] {32_507}, Deflater.SYNC_FLUSH);
        storedThenMatched(70_000, new int[] {32_506}, Deflater.SYNC_FLUSH);
    }

    /** One input buffer, refilled and given new bounds between calls without another setInput. */
    static void reframed() {
        System.out.println("== one input buffer, new bounds between calls");
        for (boolean sliced : new boolean[] {false, true}) {
            for (int level : new int[] {0, 1, 6}) {
                ByteBuffer in = sliced ? ByteBuffer.wrap(new byte[70_100], 100, 70_000).slice() : ByteBuffer.allocate(70_000);
                Deflater d = new Deflater(level);
                d.setInput(in);
                ByteArrayOutputStream plain = new ByteArrayOutputStream();
                ByteArrayOutputStream packed = new ByteArrayOutputStream();
                for (int step = 0; step < 40; step++) {
                    int start = random(500);
                    int end = start + random(step % 3 == 0 ? 69_000 : 300);
                    in.clear();
                    for (int i = start; i < end; i++) in.put(i, (byte) random(32));
                    in.limit(end).position(start);
                    if (step % 11 == 10) d.setLevel(step % 10);
                    byte[] out = new byte[new int[] {0, 1, 5, 6, 70_000}[step % 5]];
                    long read = d.getBytesRead(), written = d.getBytesWritten();
                    int n = d.deflate(out);
                    if (d.getBytesRead() - read != in.position() - start || d.getBytesWritten() - written != n) throw new AssertionError("reframed counts");
                    for (int i = start; i < in.position(); i++) plain.write(in.get(i));
                    packed.write(out, 0, n);
                    if (step % 5 == 4) {
                        for (int retries = 0; !d.needsInput(); retries++) {
                            if (retries > 3) throw new AssertionError("generous output must consume reframed input");
                            int at = in.position();
                            byte[] more = new byte[100000];
                            int count = d.deflate(more);
                            for (int i = at; i < in.position(); i++) plain.write(in.get(i));
                            packed.write(more, 0, count);
                        }
                        if (in.position() != end) throw new AssertionError("reframed end");
                    }
                }
                d.finish();
                byte[] out = new byte[100_000];
                while (!d.finished()) {
                    int start = in.position();
                    int n = d.deflate(out);
                    for (int i = start; i < in.position(); i++) plain.write(in.get(i));
                    packed.write(out, 0, n);
                }
                check(packed.toByteArray(), false, null, plain.toByteArray());
                if (d.getBytesRead() != plain.size() || d.getBytesWritten() != packed.size()) throw new AssertionError("reframed totals");
                System.out.println("sliced " + sliced + " level " + level + ": read back, counts agree");
                d.end();
            }
        }
    }

    /** Arbitrary call orders check ranges and counters; complete streams are checked separately. */
    static void randomCalls(int sequences) {
        System.out.println("== random calls");
        byte[][] pool = {words(100), noise(100), words(3000), noise(20_000), words(50_000), new byte[70_000],
            repeat(noise(5), 40_000), new byte[0]};
        for (int s = 1; s <= sequences; s++) {
            seed = s;
            Deflater d = new Deflater(random(11) - 1, random(2) == 0);
            for (int step = 3 + random(40); step > 0; step--) {
                try {
                    switch (random(12)) {
                        case 0, 1 -> {
                            byte[] data = pool[random(pool.length)];
                            int off = data.length == 0 ? 0 : random(Math.min(data.length, 90));
                            d.setInput(data, off, data.length - off);
                        }
                        case 2, 3, 4, 5, 6 -> {
                            int room = random(3) == 0 ? random(8) : random(random(2) == 0 ? 500 : 70_000);
                            byte[] out = new byte[room];
                            long before = d.getBytesWritten();
                            int made = d.deflate(out, 0, room, new int[] {0, 0, 0, 2, 3}[random(5)]);
                            if (made < 0 || made > room || d.getBytesWritten() - before != made) throw new AssertionError("output count");
                        }
                        case 7 -> {
                            d.setLevel(random(11) - 1);
                        }
                        case 8 -> {
                            d.setStrategy(random(3));
                        }
                        case 9 -> {
                            if (random(3) == 0) d.finish();
                        }
                        case 10 -> {
                            byte[] data = pool[random(pool.length)];
                            d.setDictionary(data, 0, data.length);
                        }
                        default -> {
                            if (random(4) == 0) d.reset();
                        }
                    }
                } catch (Exception | InternalError e) {
                    // Partially drained streams can reject calls at different points. The
                    // independent call-tape tool compares exceptions at fixed barriers.
                }
                if (d.getBytesRead() < 0 || d.getBytesWritten() < 0) throw new AssertionError("negative count");
            }
            d.end();
            // These calls are selected from the seed, at encoding-independent barriers.
            for (int barrier = 0; barrier < 3; barrier++) {
                Deflater stable = new Deflater(s % 10, false);
                if (barrier == 1) {
                    stable.setInput(pool[s % pool.length]); stable.finish();
                    byte[] room = new byte[200000];
                    while (!stable.finished()) stable.deflate(room);
                } else if (barrier == 2) stable.end();
                int operation = random(9);
                final int sequence = s;
                call("random stable " + s + " " + barrier + " " + operation, stable, () -> {
                    switch (operation) {
                        case 0 -> stable.setInput((byte[]) null, -1, 1);
                        case 1 -> stable.setDictionary(pool[(sequence + 1) % pool.length]);
                        case 2 -> stable.setLevel(random(15) - 3);
                        case 3 -> stable.setStrategy(random(6) - 1);
                        case 4 -> stable.deflate(new byte[0], 0, 0, 99);
                        case 5 -> stable.deflate(new byte[200000]);
                        case 6 -> stable.reset();
                        case 7 -> stable.finish();
                        default -> stable.end();
                    }
                    return "ok";
                });
                stable.end();
            }
            if (s % 50 == 0) System.out.println("checked arbitrary sequences " + s);
        }
    }

    /** What is no change of settings, what a refused dictionary consumes, and whose lock is held. */
    static void more() {
        System.out.println("== settings unchanged, a refused dictionary, the monitor");
        Deflater d = new Deflater(6);
        d.setInput(TEXT);
        d.setLevel(6);
        d.setStrategy(Deflater.DEFAULT_STRATEGY);
        step(d, 100, Deflater.SYNC_FLUSH);
        ByteBuffer refused = ByteBuffer.wrap(TEXT, 2, 10);
        d.setInput(TEXT);
        d.finish();
        step(d, 100, Deflater.NO_FLUSH);
        call("dictionary too late", d, () -> {
            d.setDictionary(refused);
            return "";
        });
        System.out.println("position " + refused.position());
        d.end();
        call("dictionary after end", d, () -> {
            d.setDictionary(refused);
            return "";
        });
        System.out.println("position " + refused.position());
        // another thread's calls go on while this one holds the compressor's monitor
        Deflater held = new Deflater();
        synchronized (held) {
            Thread other = new Thread(() -> {
                held.setLevel(1);
                held.setInput(TEXT);
                held.deflate(new byte[20]);
                System.out.println("needsInput " + held.needsInput());
            });
            other.setDaemon(true);
            other.start();
            try {
                other.join(10_000);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            System.out.println("blocked " + other.isAlive());
        }
    }

    public static void main(String[] args) {
        arguments();
        settings();
        finishing();
        dictionaries();
        buffers();
        ended();
        overrides();
        matrix();
        pieces();
        corners();
        stored();
        reframed();
        randomCalls(600);
        more();
        dictionaryBuffers();
        repeatedResets();
    }

    /** Reset after short chains, a full table, dictionaries and flushed pieces. */
    static void repeatedResets() {
        System.out.println("== repeated resets");
        for (int level : new int[] {0, 1, 6, 9}) {
            Deflater d = new Deflater(level, true);
            for (int size : new int[] {0, 1, 2, 3, 100, 258, 259, 1024, 70000, 100}) {
                for (int kind = 0; kind < 3; kind++) {
                    byte[] data = noise(size);
                    d.reset();
                    byte[] dictionary = kind == 1 ? noise(size) : null;
                    if (dictionary != null) {
                        d.setDictionary(dictionary);
                    }
                    System.out.print(level + " " + size + " " + kind);
                    check(compress(d, true, data, 31, 37, kind == 2 ? 3 : 0), true, dictionary, data);
                    System.out.println();
                }
            }
            d.end();
        }
    }

    /** A dictionary buffer is used up when it is taken and stays as it was when it is refused. */
    static void dictionaryBuffers() {
        System.out.println("== dictionary buffers");
        for (boolean raw : new boolean[] {false, true}) {
            for (boolean begun : new boolean[] {false, true}) {
                for (ByteBuffer b : new ByteBuffer[] {
                        ByteBuffer.wrap(TEXT), ByteBuffer.wrap(TEXT, 1, 9).slice(), ByteBuffer.wrap(TEXT).asReadOnlyBuffer()}) {
                    Deflater d = new Deflater(6, raw);
                    if (begun) {
                        d.setInput(TEXT);
                        d.deflate(new byte[100]);
                    }
                    b.position(2);
                    String result;
                    try {
                        d.setDictionary(b);
                        result = "taken";
                    } catch (IllegalArgumentException e) {
                        result = e.toString();
                    }
                    System.out.println("raw " + raw + " begun " + begun + ": " + result + ", position " + b.position() + " of " + b.limit());
                    d.end();
                    b.position(3);
                    try {
                        d.setDictionary(b);
                    } catch (IllegalStateException e) {
                        System.out.println("ended: " + e.getMessage() + ", position " + b.position());
                    }
                }
            }
        }
    }
}
