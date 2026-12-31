import java.util.Arrays;
import java.util.zip.Inflater;

/** The same operations on the JVM while recording and on the compiled program while replaying. */
final class Twin {
    static final class Difference extends RuntimeException {
        Difference(String message) {
            super(message);
        }
    }

    private final Inflater z;
    private byte[] output = new byte[0];
    byte[] previous;
    private byte[] held;
    long calls;
    int produced;
    String thrown;

    Twin(boolean nowrap) {
        Replay.command(Replay.Op.INFLATER, nowrap ? 1 : 0);
        z = new Inflater(nowrap);
        compare();
    }

    static String describe(Throwable t) {
        // The JVM's helpful NullPointerException message names its own locals.
        return t instanceof NullPointerException
                ? t.getClass().getName()
                : t.getClass().getName() + ": " + t.getMessage();
    }

    private interface Action {
        int run() throws Exception;
    }

    private void call(Action action) {
        calls++;
        produced = -1;
        thrown = null;
        try {
            produced = action.run();
        } catch (Exception e) {
            thrown = describe(e);
        }
        Replay.compare("outcome", thrown == null ? String.valueOf(produced) : thrown);
        compare();
    }

    @SuppressWarnings("deprecation")
    private void compare() {
        Replay.compare("input and flags", z.getRemaining() + " " + z.needsInput()
                + " " + z.needsDictionary() + " " + z.finished());
        for (int i = 0; i < 5; i++) {
            String value;
            try {
                value = Long.toString(switch (i) {
                    case 0 -> z.getBytesRead();
                    case 1 -> z.getBytesWritten();
                    case 2 -> z.getTotalIn();
                    case 3 -> z.getTotalOut();
                    default -> z.getAdler();
                });
            } catch (RuntimeException e) {
                value = describe(e);
            }
            Replay.compare("counter " + i, value);
        }
    }

    int remaining() { return z.getRemaining(); }
    boolean needsInput() { return z.needsInput(); }
    boolean needsDictionary() { return z.needsDictionary(); }
    boolean finished() { return z.finished(); }

    void setInput(byte[] data, int off, int len) {
        if (data == previous) {
            Replay.command(Replay.Op.REUSE_INPUT, off, len);
        } else {
            Replay.command(Replay.Op.INPUT, off, len);
            Replay.send(data);
            previous = data;
        }
        call(() -> {
            z.setInput(data, off, len);
            return 0;
        });
    }

    void hold() {
        Replay.command(Replay.Op.HOLD);
        held = previous;
    }

    void change(int index, int bits) {
        Replay.command(Replay.Op.CHANGE, index, bits);
        held[index] ^= (byte) bits;
    }

    void setDictionary(byte[] data, int off, int len) {
        Replay.command(Replay.Op.DICT, off, len);
        Replay.send(data);
        call(() -> {
            z.setDictionary(data, off, len);
            return 0;
        });
    }

    byte[] inflate(int size, int off, int len) {
        Replay.command(Replay.Op.INFLATE, size, off, len);
        byte fill = 0;
        if (output.length != size) {
            output = new byte[size];
        } else {
            fill = 0x5a;
            Arrays.fill(output, fill);
        }
        call(() -> z.inflate(output, off, len));
        Replay.buffer(output, fill);
        return output;
    }

    void inflateNull() {
        Replay.command(Replay.Op.NULL_OUTPUT);
        call(() -> z.inflate(null, 0, 0));
    }

    void reset() {
        Replay.command(Replay.Op.RESET);
        call(() -> {
            z.reset();
            return 0;
        });
    }

    void end() {
        Replay.command(Replay.Op.END);
        call(() -> {
            z.end();
            return 0;
        });
    }
}
