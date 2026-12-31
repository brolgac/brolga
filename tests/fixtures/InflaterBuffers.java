import java.nio.ByteBuffer;
import java.nio.ReadOnlyBufferException;
import java.util.Arrays;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/** Sliced and read-only input, refills, overlapping ranges and positions at a failure. */
public class InflaterBuffers {
    // The dictionary stream of InflaterCalls, inside a larger array.
    static byte[] stream() {
        String hex = "000078bb1d540489cb00b11532904400402506bd00";
        byte[] bytes = new byte[hex.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        }
        return bytes;
    }

    static void decode(boolean damaged) throws Exception {
        byte[] packed = stream();
        if (damaged) packed[packed.length - 2]++;
        try (Inflater z = new Inflater()) {
            ByteBuffer input = ByteBuffer.wrap(packed, 1, packed.length - 1).slice().asReadOnlyBuffer();
            input.position(1).limit(3);
            z.setInput(input);
            ByteBuffer out = ByteBuffer.allocate(40).position(1).slice().position(2);
            System.out.println(z.inflate(out) + " " + input.position() + " " + z.needsInput());
            input.limit(input.capacity());
            System.out.println(z.getRemaining() + " " + z.inflate(out) + " " + z.needsDictionary());
            ByteBuffer dict = ByteBuffer.wrap("!hello, world".getBytes()).asReadOnlyBuffer();
            try {
                z.setDictionary(dict);
            } catch (IllegalArgumentException e) {
                System.out.println("bad dictionary " + dict.position());
            }
            dict.position(1);
            z.setDictionary(dict);
            System.out.println(dict.position() + " " + z.needsDictionary());
            try {
                z.inflate(out.asReadOnlyBuffer());
            } catch (ReadOnlyBufferException e) {
                System.out.println("read-only " + input.position());
            }
            try {
                System.out.println(z.inflate(out));
            } catch (DataFormatException e) {
                System.out.println(e.getMessage());
            }
            System.out.println(input.position() + " " + out.position() + " " + z.getRemaining()
                    + " " + z.getBytesRead() + " " + z.getBytesWritten() + " " + z.finished());
            System.out.println(Arrays.toString(out.array()));
            z.reset();
            input.rewind();
            System.out.println(z.getRemaining() + " " + z.needsInput());
        }
    }

    public static void main(String[] args) throws Exception {
        decode(false);
        decode(true);
        for (int offset : new int[] {16, 18, 24}) {
            byte[] both = new byte[64];
            System.arraycopy(stream(), 8, both, offset, 8);
            try (Inflater z = new Inflater(true)) {
                z.setDictionary("hello, world".getBytes());
                ByteBuffer source = ByteBuffer.wrap(both, offset, 9);
                z.setInput(source);
                ByteBuffer dest = ByteBuffer.wrap(both, 0, 18);
                System.out.println(z.inflate(dest) + " " + source.position() + " " + dest.position()
                        + " " + z.getRemaining() + " " + new String(both, 0, 18));
            }
        }
    }
}
