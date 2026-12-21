import java.io.ByteArrayInputStream;
import java.io.IOError;
import java.io.IOException;
import java.io.InputStream;

/** A stream set before the first {@code IO.readln} is the one it reads, and its failures. */
public class IoReadlnReplaced {
    static final class Unplugged extends InputStream {
        private final InputStream first = new ByteArrayInputStream("one\ntwo\n".getBytes());

        @Override
        public int read() throws IOException {
            int b = first.read();
            if (b < 0) {
                throw new IOException("unplugged");
            }
            return b;
        }

        @Override
        public int read(byte[] into, int from, int length) throws IOException {
            int b = read();
            into[from] = (byte) b;
            return 1;
        }

        @Override
        public int available() {
            return 0;
        }
    }

    public static void main(String[] args) {
        System.setIn(new Unplugged());
        System.out.println(IO.readln());
        System.setIn(new ByteArrayInputStream("not read\n".getBytes()));
        System.out.println(IO.readln());
        try {
            IO.readln();
        } catch (IOError e) {
            System.out.println("IOError: " + e.getCause().getMessage());
        }
    }
}
