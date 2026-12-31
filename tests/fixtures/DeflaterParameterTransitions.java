import java.util.zip.Deflater;
import java.util.zip.Inflater;
import java.util.Arrays;

/** Level and strategy changes after a complete finish, and their survival across reset. */
public class DeflaterParameterTransitions {
    public static void main(String[] args) throws Exception {
        byte[] input = new byte[1000];
        Arrays.fill(input, (byte) 42);
        for (int level = 0; level <= 9; level++) for (int strategy = 0; strategy <= 2; strategy++) {
            for (int next = -1; next <= 9; next++) for (int targetStrategy = 0; targetStrategy <= 2; targetStrategy++) {
                try (Deflater d = new Deflater(level)) {
                    d.setStrategy(strategy);
                    d.setInput(input);
                    d.finish();
                    byte[] packed = new byte[3000];
                    while (!d.finished()) d.deflate(packed);
                    d.setLevel(next);
                    d.setStrategy(targetStrategy);
                    String result;
                    try { d.deflate(packed); result = "accepted"; }
                    catch (InternalError e) { result = e.toString(); }
                    System.out.print(level + " " + strategy + " -> " + next + " " + targetStrategy + " " + result);
                    d.reset();
                    d.setInput(input);
                    d.finish();
                    int size = 0;
                    while (!d.finished()) size += d.deflate(packed, size, packed.length - size);
                    try (Deflater reference = new Deflater(next)) {
                        reference.setStrategy(targetStrategy); reference.setInput(input); reference.finish();
                        byte[] expected = new byte[3000]; int count = 0;
                        while (!reference.finished()) count += reference.deflate(expected, count, expected.length - count);
                        if (!Arrays.equals(Arrays.copyOf(packed, size), Arrays.copyOf(expected, count)))
                            throw new AssertionError("reset settings differ from a fresh engine");
                    }
                    try (Inflater z = new Inflater()) {
                        z.setInput(packed, 0, size);
                        byte[] plain = new byte[input.length + 1];
                        int n = z.inflate(plain);
                        System.out.println(" reset " + z.finished() + " " + Arrays.equals(input, Arrays.copyOf(plain, n))
                                + " fresh settings agree");
                    }
                }
            }
        }
    }
}
