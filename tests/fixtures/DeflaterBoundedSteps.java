import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.io.OutputStream;

/** Built-in bounded stream steps do not introduce a new scheduling boundary. */
public class DeflaterBoundedSteps {
    static volatile long turns;
    static volatile boolean stop;
    static volatile boolean active, outside, flushed;
    static volatile Throwable failure;
    public static void main(String[] args) throws Exception {
        boolean control = args.length != 0;
        DeflaterOutputStream[] stream = new DeflaterOutputStream[1];
        Thread peer = Thread.ofVirtual().start(() -> {
            try {
                while (!stop) {
                    turns++;
                    if (active && !flushed) {
                        stream[0].flush();
                        if (!control && !outside) throw new AssertionError("flush crossed an active compression step");
                        flushed = true;
                    }
                    Thread.yield();
                }
            } catch (Throwable t) { failure = t; }
        });
        try (Deflater d = new Deflater()) {
            byte[] input = new byte[8192], output = new byte[65536];
            while (turns == 0) Thread.yield();
            d.setInput(input); d.finish();
            // Make the next scheduler check due, without yielding in this task.
            long until = System.nanoTime() + 20000000;
            while (System.nanoTime() < until) { }
            long before = turns;
            d.deflate(output);
            if (!control && turns != before) throw new AssertionError("bounded step gave a turn");
            d.reset();
            stream[0] = new DeflaterOutputStream(new OutputStream() {
                @Override public void write(int b) { outside = true; }
                @Override public void write(byte[] b, int off, int len) { outside = true; }
            }, d, 65536);
            input = new byte[32 << 20];
            until = System.nanoTime() + 20000000;
            while (System.nanoTime() < until) { }
            before = turns;
            active = true;
            stream[0].write(input);
            outside = true;
            if (!control && turns == before) throw new AssertionError("large step did not give turns");
            while (!flushed && failure == null) Thread.yield();
            if (failure != null) throw new AssertionError(failure);
            active = false;
            stream[0].finish();
        } finally { stop = true; peer.join(); }
        System.out.println("bounded step stays whole");
    }
}
