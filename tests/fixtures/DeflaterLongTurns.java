import java.util.Arrays;
import java.util.zip.Deflater;

/** Observe progress inside dictionary checksumming and after the first overlap copy is committed. */
public class DeflaterLongTurns {
    static volatile long turns;
    static volatile boolean stop;
    static volatile boolean copying;
    static volatile boolean copiedInParts;
    static byte[] shared, expected;
    static int marker;
    static volatile Deflater owner;
    static volatile boolean endedDuringCall;
    static volatile boolean dictionaryActive, dictionaryReturned, dictionaryEnded, compressionReturned;

    public static void main(String[] args) throws Exception {
        boolean control = args.length != 0;
        shared = new byte[(256 << 20) + (1 << 20)];
        int size = 256 << 20, x = 439;
        for (int i = 0; i < size; i++) {
            x = x * 1664525 + 1013904223; shared[i] = (byte) (x >>> 24);
        }
        shared[0] = 42;
        Thread peer = Thread.ofVirtual().start(() -> {
            while (!stop) {
                turns++;
                if (dictionaryActive && owner != null) {
                    owner.end();
                    if (!dictionaryReturned) throw new AssertionError("end returned during dictionary call");
                    dictionaryEnded = true;
                }
                if (copying && shared[0] == expected[0] && shared[marker] != expected[marker]) {
                    copiedInParts = true;
                    Deflater current = owner;
                    if (current != null) {
                        current.end();
                        if (!compressionReturned) throw new AssertionError("end returned during compression call");
                        try (Deflater next = new Deflater(6); Deflater fresh = new Deflater(6)) {
                            byte[] plain = new byte[1000], a = new byte[2000], b = new byte[2000];
                            next.setInput(plain); next.finish(); fresh.setInput(plain); fresh.finish();
                            int n = next.deflate(a), m = fresh.deflate(b);
                            if (n != m || !Arrays.equals(a, 0, n, b, 0, m)) throw new AssertionError("concurrent handoff");
                        }
                        endedDuringCall = true;
                    }
                }
                Thread.yield();
            }
        });
        try {
            while (turns == 0) Thread.yield();
            try (Deflater d = new Deflater()) {
                long before = turns;
                if (!control) owner = d;
                dictionaryActive = true;
                d.setDictionary(shared, 0, 64 << 20);
                dictionaryReturned = true;
                dictionaryActive = false;
                if (turns == before) throw new AssertionError("dictionary did not give turns");
                if (!control) while (!dictionaryEnded) Thread.yield();
                owner = null;
            }
            System.out.println("dictionary gives turns");
            expected = new byte[shared.length];
            int length;
            try (Deflater reference = new Deflater(0)) {
                reference.setInput(shared, 0, size); reference.finish();
                length = reference.deflate(expected);
                if (!reference.finished()) throw new AssertionError("reference did not finish");
            }
            marker = length - 1;
            while (expected[marker] == shared[marker]) marker--;
            copying = true;
            if (control) {
                for (int at = 0; at < length; at += 1024)
                    System.arraycopy(expected, at, shared, at, Math.min(1024, length - at));
            } else try (Deflater d = new Deflater(0)) {
                d.setInput(shared, 0, size); d.finish();
                owner = d;
                int made = d.deflate(shared);
                compressionReturned = true;
                if (!d.finished() || made != length)
                    throw new AssertionError("overlap counts");
            }
            copying = false;
            if (!Arrays.equals(shared, 0, length, expected, 0, length)) throw new AssertionError("overlap bytes");
            if (!copiedInParts) throw new AssertionError("overlap copy-back did not give turns");
            System.out.println("overlap copy-back gives turns");
        } finally { stop = true; peer.join(); }
        if (!control && !endedDuringCall) throw new AssertionError("end did not wait for the active call");
        System.out.println("end waits; handoff has one new owner");
    }
}
