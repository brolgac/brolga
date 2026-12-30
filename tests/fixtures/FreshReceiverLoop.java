import java.util.function.IntConsumer;

/**
 * A method with a loop that calls back, called on an object that its caller made for the call, on
 * one it made once for many calls, and on one it was given. The callers are too large to take such
 * a method without a reason.
 */
public class FreshReceiverLoop {
    static final class Range {
        final int from;
        final int to;

        Range(int from, int to) {
            this.from = from;
            this.to = to;
        }

        void each(IntConsumer action) {
            for (int i = from; i < to; i++) {
                action.accept(i);
            }
        }
    }

    static int total;

    static int made(int a, int b, int c, int d) {
        int low = a * 3 + b * 5 - c * 7 + d;
        int high = low + (a ^ b) + (c & d) + (a | d) + (b ^ c);
        int mixed = (low << 2) + (high >> 1) - (a + b) * (c - d) + (low ^ high) + (a - c) * 11;
        new Range(low & 7, (high & 15) + 8).each(i -> total += i);
        return mixed + total * 31 + (low & high) - (a * d) + (b * c);
    }

    static int given(Range range, int a, int b, int c, int d) {
        int low = a * 3 + b * 5 - c * 7 + d;
        int high = low + (a ^ b) + (c & d) + (a | d) + (b ^ c);
        int mixed = (low << 2) + (high >> 1) - (a + b) * (c - d) + (low ^ high) + (a - c) * 11;
        range.each(i -> total += i);
        return mixed + total * 31 + (low & high) - (a * d) + (b * c);
    }

    static int madeOnce(int a, int b, int c, int d) {
        int low = a * 3 + b * 5 - c * 7 + d;
        int high = low + (a ^ b) + (c & d) + (a | d) + (b ^ c);
        int mixed = (low << 2) + (high >> 1) - (a + b) * (c - d) + (low ^ high) + (a - c) * 11;
        Range range = new Range(low & 7, (high & 15) + 8);
        for (int i = 0; i < d; i++) {
            range.each(j -> total += j);
        }
        return mixed + total * 31 + (low & high) - (a * d) + (b * c);
    }

    public static void main(String[] args) {
        int n = args.length;
        System.out.println(made(n + 1, n + 2, n + 3, n + 4));
        System.out.println(given(new Range(n + 2, n + 9), n + 1, n + 2, n + 3, n + 4));
        System.out.println(given(new Range(n + 5, n), n + 4, n + 3, n + 2, n + 1));
        System.out.println(madeOnce(n + 1, n + 2, n + 3, n + 4));
        System.out.println(total);
    }
}
