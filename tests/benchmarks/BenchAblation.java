public class BenchAblation {
    interface Metric {
        int normSq();
    }

    static final class Vec2 implements Metric {
        final int x;
        final int y;

        Vec2(int x, int y) {
            this.x = x;
            this.y = y;
        }

        @Override
        public int normSq() {
            return x * x + y * y;
        }
    }

    static long benchChaAndEscape(int n) {
        long total = 0;
        for (int i = 0; i < n; i++) {
            Metric m = new Vec2(i & 1023, (i + 1) & 1023);
            total += m.normSq();
        }
        return total;
    }

    static long benchArrayBounds(int[] arr, int reps) {
        long sum = 0;
        for (int r = 0; r < reps; r++) {
            for (int i = 0; i < arr.length; i++) {
                arr[i] = (i * 3 + r) & 65535;
            }
            for (int i = 0; i < arr.length; i++) {
                sum += arr[i];
            }
        }
        return sum;
    }

    public static void main(String[] args) {
        long a = benchChaAndEscape(5_000_000);
        int[] arr = new int[4096];
        long b = benchArrayBounds(arr, 10_000);
        System.out.println(a);
        System.out.println(b);
    }
}
