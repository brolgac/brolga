import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;
import java.util.zip.GZIPInputStream;

/**
 * The JVM generates the calls and writes each observation into a pipe. The compiled program
 * repeats those calls, comparing in order. A missing end marker (including a JVM failure)
 * or any mismatch fails the run. Each new subject replaces the last one.
 */
final class Replay {
    enum Op {
        CASE, INFLATER, INPUT, REUSE_INPUT, HOLD, CHANGE, DICT, INFLATE, NULL_OUTPUT, RESET, END,
        STREAM, READ, BYTE, SKIP, AVAILABLE, CLOSE, STREAM_DICT, MARKS, GZIP_FILE, DONE
    }

    static DataOutputStream out;
    static DataInputStream in;
    static long step;
    static long caseNumber;
    static Op current;
    static long allowed;

    static void start() {
        out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(FileDescriptor.out), 65536));
    }

    static void startCase(long number) {
        caseNumber = number;
        command(Op.CASE, (int) (number >>> 32), (int) number);
    }

    static void command(Op op, int... fields) {
        current = op;
        step++;
        if (out == null) return;
        try {
            out.writeByte(op.ordinal());
            for (int v : fields) out.writeInt(v);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void send(byte[] bytes) {
        if (out == null) return;
        try {
            out.writeInt(bytes == null ? -1 : bytes.length);
            if (bytes != null) out.write(bytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static byte[] receive() throws IOException {
        int n = in.readInt();
        if (n < 0) return null;
        byte[] bytes = new byte[n];
        in.readFully(bytes);
        return bytes;
    }

    static String oracle(String observation) {
        if (out != null) {
            send(observation == null ? null : observation.getBytes(StandardCharsets.UTF_8));
            return observation;
        }
        try {
            byte[] bytes = receive();
            return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void compare(String name, String value) {
        String expected = oracle(value);
        if (!Objects.equals(expected, value)) difference(name, expected, value);
    }

    static void difference(String name, Object expected, Object got) {
        throw new AssertionError("case " + caseNumber + ", command " + step + " " + current + ", " + name
                + ", JVM " + expected + ", compiled " + got);
    }

    // Encode a run of unchanged fill bytes at the end. Check the entire run on replay.
    static void buffer(byte[] bytes, byte fill) {
        if (bytes == null) return;
        try {
            if (out != null) {
                int n = bytes.length;
                while (n > 0 && bytes[n - 1] == fill) n--;
                out.writeInt(n);
                out.write(bytes, 0, n);
            } else {
                int n = in.readInt();
                for (int i = 0; i < bytes.length; i++) {
                    byte expected = i < n ? in.readByte() : fill;
                    if (expected != bytes[i]) difference("byte " + i, expected, bytes[i]);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void gzipFile(byte[] data, byte[] want) throws IOException {
        command(Op.GZIP_FILE);
        send(data);
        send(want);
        try (var gzip = new GZIPInputStream(new ByteArrayInputStream(data))) {
            if (!Arrays.equals(gzip.readAllBytes(), want)) throw new AssertionError("wrong gzip file");
        }
    }

    public static void main(String[] args) throws IOException {
        in = new DataInputStream(new BufferedInputStream(System.in, 65536));
        Twin t = null;
        StreamTwin s = null;
        Op[] commands = Op.values();
        for (;;) {
            Op op = commands[in.readUnsignedByte()];
            switch (op) {
                case CASE -> startCase(in.readLong());
                case INFLATER -> t = new Twin(in.readInt() != 0);
                case INPUT, DICT -> {
                    int offset = in.readInt();
                    int length = in.readInt();
                    byte[] bytes = receive();
                    if (op == Op.INPUT) t.setInput(bytes, offset, length);
                    else t.setDictionary(bytes, offset, length);
                }
                case REUSE_INPUT -> t.setInput(t.previous, in.readInt(), in.readInt());
                case HOLD -> t.hold();
                case CHANGE -> t.change(in.readInt(), in.readInt());
                case INFLATE -> t.inflate(in.readInt(), in.readInt(), in.readInt());
                case NULL_OUTPUT -> t.inflateNull();
                case RESET -> t.reset();
                case END -> t.end();
                case STREAM -> s = StreamTwin.replay();
                case READ -> s.read(in.readInt(), in.readInt(), in.readInt());
                case BYTE -> s.read();
                case SKIP -> s.skip(in.readLong());
                case AVAILABLE -> s.available();
                case CLOSE -> s.close();
                case STREAM_DICT -> s.dictionary(receive());
                case MARKS -> s.marks();
                case GZIP_FILE -> gzipFile(receive(), receive());
                case DONE -> {
                    if (in.read() != -1) throw new AssertionError("more after end");
                    System.out.println(step + " commands matched, " + allowed + " allowed differences after a long skip");
                    return;
                }
            }
        }
    }
}
