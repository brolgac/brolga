public class OptVirtualAndEscape {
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

    static long computeMetricLoop(int n) {
        long total = 0;
        for (int i = 0; i < n; i++) {
            Metric m = new Vec2(i, i + 1);
            total += m.normSq();
        }
        return total;
    }

    static int callMetric(Metric m) {
        return m.normSq();
    }

    public static void main(String[] args) {
        System.out.println(computeMetricLoop(1000));
        System.out.println(callMetric(new Vec2(3, 4)));

        // Verify devirtualized call still throws NullPointerException on null receiver.
        try {
            Metric nil = null;
            System.out.println(callMetric(nil));
        } catch (NullPointerException ex) {
            System.out.println("caught-devirt-npe");
        }
    }
}
