import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Base64;

/**
 * What the encoder's stream holds after a write below fails during write(byte[]): the held bytes
 * stay when the unit that completes them fails, and nothing is held once that unit has gone out.
 * It checks itself, without the JVM.
 */
public class Base64StreamAfterFailure {
    static final class Sink extends OutputStream {
        final ByteArrayOutputStream data = new ByteArrayOutputStream();
        int writes;
        int failWrite;

        void count() throws IOException {
            if (++writes == failWrite) {
                throw new IOException("below");
            }
        }

        @Override
        public void write(int b) throws IOException {
            count();
            data.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            count();
            data.write(b, off, len);
        }
    }

    public static void main(String[] args) throws IOException {
        int wrong = 0;
        // Lines of four put a separator, its own write, before every unit after the first.
        Base64.Encoder[] encoders = {Base64.getEncoder(), Base64.getMimeEncoder(4, new byte[] {'*'})};
        Base64.Decoder[] decoders = {Base64.getDecoder(), Base64.getMimeDecoder()};
        for (int k = 0; k < encoders.length; k++) {
            int writesPerUnit = k + 1;
            for (int held = 0; held <= 2; held++) {
                for (int length = 3; length <= 12; length++) {
                    // Without lines, the held bytes' unit is one write and all later units another.
                    int afterHeld = held == 0 ? length : length - (3 - held);
                    int writes = k == 0 ? (held > 0 ? 1 : 0) + (afterHeld >= 3 ? 1 : 0) : (held + length) / 3 * 2;
                    for (int failing = 1; failing <= writes; failing++) {
                        Sink sink = new Sink();
                        OutputStream out = encoders[k].wrap(sink);
                        out.write(new byte[] {0x21, 0x22, 0x23});
                        byte[] before = new byte[held];
                        for (int i = 0; i < held; i++) {
                            before[i] = (byte) (0x11 * (i + 1));
                            out.write(before[i]);
                        }
                        byte[] array = new byte[length];
                        for (int i = 0; i < length; i++) array[i] = (byte) (0x40 + i);
                        sink.failWrite = sink.writes + failing;
                        boolean threw = false;
                        try {
                            out.write(array);
                        } catch (IOException e) {
                            threw = true;
                        }
                        sink.failWrite = 0;
                        sink.data.reset();
                        byte[] next = {(byte) 0xaa, (byte) 0xbb, (byte) 0xcc};
                        out.write(next);
                        out.close();

                        byte[] kept = held > 0 && failing <= writesPerUnit ? before : new byte[0];
                        byte[] expected = Arrays.copyOf(kept, kept.length + next.length);
                        System.arraycopy(next, 0, expected, kept.length, next.length);
                        byte[] got = decoders[k].decode(sink.data.toByteArray());
                        if (!threw || !Arrays.equals(got, expected)) {
                            wrong++;
                            System.out.println("encoder " + k + " held " + held + " array " + length + " failing "
                                    + failing + ": " + Arrays.toString(got));
                        }
                    }
                }
            }
        }
        System.out.println(wrong + " wrong");
    }
}
