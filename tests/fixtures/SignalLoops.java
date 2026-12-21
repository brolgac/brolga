/**
 * Loops a signal arrives in. `MODE` picks one, and each prints `ready` before it.
 *
 * <p>A compiled loop polls for the signal unless it is proven to end quickly. The modes whose
 * names start with `ends` are such loops, long enough for the signal to arrive inside. Those
 * starting with `slow` also end, but their bodies hold a very slow instruction or too much
 * work, so they poll. The others look counted but never end, so a signal stops them only if they
 * poll.
 */
public class SignalLoops {
    static boolean forever = true;
    static int sink;
    /** Nonzero once a loop that ends has begun, which means nothing once `done` is set. */
    static int progress;
    static boolean done;
    static double real;
    static double factor = 1.0000000001;
    static long wide;

    public static void main(String[] args) {
        Runtime.getRuntime().addShutdownHook(new Thread(() ->
                System.out.println(progress != 0 && !done ? "hook inside the loop" : "hook")));
        // Zero, in a way the compiler cannot know.
        int zero = args.length;
        String mode = System.getenv("MODE");
        // A slow loop counts as begun from here, so the hook reports it wherever the signal lands.
        if (mode.startsWith("slow")) {
            progress = 1;
        }
        ready();
        switch (mode) {
            case "endsUpToMaximum" -> {
                for (int i = 0; i < Integer.MAX_VALUE; i++) {
                    progress = i | 1;
                }
            }
            case "endsDownToMinimum" -> {
                for (int i = 0; i > Integer.MIN_VALUE; i--) {
                    progress = i | 1;
                }
            }
            case "endsByStride" -> {
                for (int i = Integer.MIN_VALUE; i <= Integer.MAX_VALUE - 3; i += 3) {
                    progress = i | 1;
                }
            }
            // Every value but one, the longest a counted loop can be.
            case "endsNotEqual" -> {
                for (int i = 1; i != 0; i++) {
                    progress = i | 1;
                }
            }
            case "endsAtParameter" -> upTo(Integer.MAX_VALUE - zero);
            case "endsDividingByConstant" -> {
                for (int i = 1; i != 0; i++) {
                    progress = (i / 7) | 1;
                }
            }
            // One remainder fits beside a multiplication.
            case "endsFilteringByRemainder" -> {
                for (int i = 1; i != 0; i++) {
                    if (i % 3 == 0) {
                        progress = (i * i) | 1;
                    }
                }
            }
            case "slowIntDivision" -> {
                int x = 0;
                int divisor = zero + 3;
                for (int i = 1; i != 0; i++) {
                    x = (x + i) / divisor;
                }
                sink = x;
            }
            case "slowTwoRemainders" -> {
                int x = 0;
                for (int i = 1; i != 0; i++) {
                    x = (x + i) % 1000003 % 997;
                }
                sink = x;
            }
            case "slowLongRemainder" -> {
                long x = 0;
                for (int i = 1; i != 0; i++) {
                    x = (x + i) % 1_000_003L;
                }
                wide = x;
            }
            case "slowDoubleDivision" -> {
                double x = 1;
                for (int i = 1; i != 0; i++) {
                    x = x / 1.0000001 + 1;
                }
                real = x;
            }
            case "slowDoubleRemainder" -> {
                double x = 0;
                for (int i = 1; i != 0; i++) {
                    x = (x + i) % 7.5;
                }
                real = x;
            }
            case "slowSquareRoot" -> {
                double x = 0;
                for (int i = 1; i != 0; i++) {
                    x = Math.sqrt(x + i);
                }
                real = x;
            }
            // Four multiplications that each wait for the one before.
            case "slowLongBody" -> {
                double x = 1;
                double a = factor;
                for (int i = 1; i != 0; i++) {
                    x = x * a * a * a * a;
                }
                real = x;
            }
            case "slowConversion" -> {
                int x = 0;
                for (int i = 1; i != 0; i++) {
                    x = (int) (x * 0.5 + i);
                }
                sink = x;
            }
            case "stepFromVariable" -> stepBy(zero);
            case "stepIsZero" -> {
                int step = 0;
                for (int i = 0; i < 10; i += step) {
                    sink++;
                }
            }
            case "boundMoves" -> {
                int bound = zero + 1;
                for (int i = 0; i != bound; i++) {
                    bound++;
                }
            }
            case "longCounter" -> {
                for (long i = 0; i < Long.MAX_VALUE; i++) {
                    sink++;
                }
            }
            case "byteCounter" -> {
                for (byte i = 0; i < 200; i++) {
                    sink++;
                }
            }
            case "wrapsPastLessOrEqual" -> {
                for (int i = 0; i <= Integer.MAX_VALUE; i++) {
                    sink++;
                }
            }
            case "wrapsPastGreaterOrEqual" -> {
                for (int i = 0; i >= Integer.MIN_VALUE; i--) {
                    sink++;
                }
            }
            case "wrapsPastByStride" -> {
                for (int i = 0; i < Integer.MAX_VALUE; i += 2) {
                    sink++;
                }
            }
            case "wrapsPastParameterByStride" -> byTwoUpTo(Integer.MAX_VALUE - zero);
            case "strideMissesNotEqual" -> {
                for (int i = 0; i != 5; i += 2) {
                    sink++;
                }
            }
            case "counterReset" -> {
                for (int i = 0; i < 10; i++) {
                    if (i == 5) {
                        i = 0;
                    }
                }
            }
            case "stepSkipped" -> {
                int i = zero;
                while (i < 10) {
                    if (i != 5) {
                        i++;
                    }
                }
            }
            // The step starts from a copy taken before the loop, so `i` stays at 1. With two
            // stores reaching it, the copy remains a load of `i`.
            case "staleCounter" -> {
                int i = zero;
                if (zero > 0) {
                    i = 3;
                }
                int start = i;
                while (i < 10) {
                    i = start + 1;
                }
                sink = i;
            }
            case "throwSkipsStep" -> {
                int[] one = new int[1];
                int i = zero;
                while (i < 10) {
                    try {
                        one[i] = 1;
                        i++;
                    } catch (ArrayIndexOutOfBoundsException e) {
                        sink++;
                    }
                }
            }
            case "innerLoopForever" -> {
                for (int i = 0; i < 10; i++) {
                    while (forever) {
                        sink++;
                    }
                }
            }
            default -> throw new AssertionError("unknown mode");
        }
        done = true;
        // The signal may still be on its way.
        while (forever) {
            sink++;
        }
    }

    static void ready() {
        System.out.println("ready");
        System.out.flush();
    }

    static void upTo(int bound) {
        for (int i = 0; i < bound; i++) {
            progress = i | 1;
        }
    }

    static void stepBy(int step) {
        for (int i = 0; i < 10; i += step) {
            sink++;
        }
    }

    static void byTwoUpTo(int bound) {
        for (int i = 0; i < bound; i += 2) {
            sink++;
        }
    }
}
