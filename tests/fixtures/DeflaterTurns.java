import java.util.zip.Deflater;

/** Another task makes progress during one public compression call. */
public class DeflaterTurns {
    static volatile long turns;
    static volatile boolean stop;

    static class Observed extends Deflater {
        boolean progressed;
        @Override public int deflate(byte[] out, int offset, int length, int flush) {
            long before = turns;
            int n = super.deflate(out, offset, length, flush);
            progressed |= turns - before > 0;
            return n;
        }
    }

    public static void main(String[] args) throws Exception {
        byte[] input = new byte[32 << 20];
        for (int i = 0; i < input.length; i++) input[i] = (byte) (i % 31);
        byte[] output = new byte[input.length + 100000];
        Thread peer = Thread.ofVirtual().start(() -> {
            while (!stop) { turns++; Thread.yield(); }
        });
        while (turns == 0) Thread.yield();
        try (Observed d = new Observed()) {
            d.setInput(input); d.finish();
            int at = 0;
            while (!d.finished()) at += d.deflate(output, at, output.length - at, Deflater.NO_FLUSH);
            if (!d.progressed || d.getBytesRead() != input.length || d.getBytesWritten() != at) {
                throw new AssertionError("compression did not give turns");
            }
            System.out.println("peer progressed during compression");
        } finally { stop = true; peer.join(); }
    }
}
