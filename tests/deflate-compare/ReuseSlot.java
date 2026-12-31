package brolga.internal;

/** Internal native-only policy check, compiled against this project's library. */
public class ReuseSlot {
    public static void main(String[] args) {
        for (boolean raw : new boolean[] {false, true}) {
            ZipCompressor first = ZipCompressor.acquire(1, 0, raw);
            first.release();
            ZipCompressor next = ZipCompressor.acquire(9, 2, raw);
            if (first != next) throw new AssertionError("idle slot was not used");
            ZipCompressor live = ZipCompressor.acquire(0, 1, raw);
            if (live == next) throw new AssertionError("two live acquisitions share storage");
            next.release();
            ZipCompressor again = ZipCompressor.acquire(6, 0, raw);
            if (again != next || again == live) throw new AssertionError("handoff identity");
            live.release(); again.release();
            System.out.println("slot used " + raw);
        }
    }
}
