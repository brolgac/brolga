import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntBinaryOperator;
import java.util.function.IntFunction;
import java.util.function.IntToDoubleFunction;
import java.util.function.IntToLongFunction;
import java.util.function.IntUnaryOperator;

/** Arrays.parallelSort and parallelSetAll: every form, its results and what it throws. */
public class ArraysParallelSort {
    interface Call {
        Object run() throws Throwable;
    }

    static void t(String label, Call call) {
        try {
            System.out.println(label + " = " + call.run());
        } catch (Throwable e) {
            boolean helpful = e instanceof NullPointerException;
            System.out.println(label + " ! " + e.getClass().getName() + (helpful ? "" : ": " + e.getMessage()));
        }
    }

    // For what is thrown inside a call that the JVM may spread over threads: there it can arrive
    // as a new exception, with another message, from one run to the next.
    static void thrown(String label, Call call) {
        try {
            System.out.println(label + " = " + call.run());
        } catch (Throwable e) {
            System.out.println(label + " ! " + e.getClass().getName());
        }
    }

    interface Sorter<A> {
        void sort(A a);
    }

    interface RangeSorter<A> {
        void sort(A a, int from, int to);
    }

    // from, to: good ranges, reversed ones, ends outside and both at once
    static final int[][] RANGES = {
        {0, 12}, {3, 9}, {0, 0}, {5, 5}, {12, 12}, {4, 5}, {7, 3}, {13, 12}, {-1, 5}, {0, 13}, {-1, 13},
        {13, 13}, {-2, -1},
    };

    static <A> void forms(String type, java.util.function.Supplier<A> make, Sorter<A> whole, RangeSorter<A> range,
            java.util.function.Function<A, String> show) {
        t(type + " whole", () -> {
            A a = make.get();
            whole.sort(a);
            return show.apply(a);
        });
        for (int[] r : RANGES) {
            A a = make.get();
            t(type + " range " + r[0] + ".." + r[1], () -> {
                range.sort(a, r[0], r[1]);
                return "ok";
            });
            System.out.println("  " + show.apply(a));
        }
        t(type + " null", () -> {
            whole.sort(null);
            return "ok";
        });
        for (int[] r : new int[][] {{0, 0}, {2, 1}, {-1, 5}}) {
            t(type + " null range " + r[0] + ".." + r[1], () -> {
                range.sort(null, r[0], r[1]);
                return "ok";
            });
        }
    }

    // 12 values with repeats and both extremes
    static final long[] SEED = {5, -3, 127, -128, 0, 5, 1000, -1000, 2, -3, 42, 7};

    static void primitives() {
        forms("byte", () -> {
            byte[] a = new byte[SEED.length];
            for (int i = 0; i < a.length; i++) a[i] = (byte) SEED[i];
            return a;
        }, Arrays::parallelSort, Arrays::parallelSort, Arrays::toString);
        forms("char", () -> {
            char[] a = new char[SEED.length];
            for (int i = 0; i < a.length; i++) a[i] = (char) SEED[i];
            return a;
        }, Arrays::parallelSort, Arrays::parallelSort, a -> {
            StringBuilder s = new StringBuilder();
            for (char c : a) s.append((int) c).append(' ');
            return s.toString();
        });
        forms("short", () -> {
            short[] a = new short[SEED.length];
            for (int i = 0; i < a.length; i++) a[i] = (short) (SEED[i] * 31);
            return a;
        }, Arrays::parallelSort, Arrays::parallelSort, Arrays::toString);
        forms("int", () -> {
            int[] a = new int[SEED.length];
            for (int i = 0; i < a.length; i++) a[i] = (int) (SEED[i] * 100_000);
            a[0] = Integer.MIN_VALUE;
            a[1] = Integer.MAX_VALUE;
            return a;
        }, Arrays::parallelSort, Arrays::parallelSort, Arrays::toString);
        forms("long", () -> {
            long[] a = SEED.clone();
            a[0] = Long.MAX_VALUE;
            a[1] = Long.MIN_VALUE;
            return a;
        }, Arrays::parallelSort, Arrays::parallelSort, Arrays::toString);
        forms("float", () -> new float[] {
            1f, Float.NaN, -0f, 0f, Float.NEGATIVE_INFINITY, -1f, Float.POSITIVE_INFINITY, 0f, -0f, Float.NaN,
            Float.MIN_VALUE, -Float.MAX_VALUE,
        }, Arrays::parallelSort, Arrays::parallelSort, Arrays::toString);
        forms("double", () -> new double[] {
            1, Double.NaN, -0.0, 0.0, Double.NEGATIVE_INFINITY, -1, Double.POSITIVE_INFINITY, 0.0, -0.0, Double.NaN,
            Double.MIN_VALUE, -Double.MAX_VALUE,
        }, Arrays::parallelSort, Arrays::parallelSort, Arrays::toString);
    }

    record Item(int key, int order) implements Comparable<Item> {
        @Override
        public int compareTo(Item other) {
            return Integer.compare(key, other.key);
        }

        @Override
        public String toString() {
            return key + ":" + order;
        }
    }

    // keys repeat, so that the order of equal ones shows
    static Item[] items() {
        Item[] a = new Item[12];
        for (int i = 0; i < a.length; i++) a[i] = new Item((int) (SEED[i] % 4), i);
        return a;
    }

    static void objects() {
        forms("comparable", ArraysParallelSort::items, Arrays::parallelSort, Arrays::parallelSort, Arrays::toString);
        Comparator<Item> down = (x, y) -> y.key() - x.key();
        forms("comparator", ArraysParallelSort::items, a -> Arrays.parallelSort(a, down),
                (a, from, to) -> Arrays.parallelSort(a, from, to, down), Arrays::toString);
        forms("null comparator", ArraysParallelSort::items, a -> Arrays.parallelSort(a, (Comparator<Item>) null),
                (a, from, to) -> Arrays.parallelSort(a, from, to, null), Arrays::toString);
        t("empty", () -> {
            Item[] a = new Item[0];
            Arrays.parallelSort(a);
            Arrays.parallelSort(a, down);
            return a.length;
        });
        t("one null", () -> {
            Item[] a = new Item[1];
            Arrays.parallelSort(a);
            return Arrays.toString(a);
        });
        t("two nulls", () -> {
            Arrays.parallelSort(new Item[2]);
            return "ok";
        });
        t("null among others", () -> {
            Item[] a = items();
            a[6] = null;
            Arrays.parallelSort(a);
            return "ok";
        });
        t("null outside the range", () -> {
            Item[] a = items();
            a[11] = null;
            Arrays.parallelSort(a, 0, 11);
            return Arrays.toString(a);
        });
        // Which of the two types the message names first depends on the order of the comparisons.
        for (int length : new int[] {0, 2}) {
            try {
                Comparable[] a = {"a", 1};
                if (length == 0) {
                    Arrays.parallelSort(a);
                } else {
                    Arrays.parallelSort(a, 0, length);
                }
            } catch (ClassCastException e) {
                System.out.println("mixed types " + length + " ! " + e.getClass().getName());
            }
        }
        t("one element, comparator", () -> {
            Arrays.parallelSort(new String[] {"a"}, (x, y) -> {
                throw new IllegalStateException("called");
            });
            return "not called";
        });
        t("one element range, comparator", () -> {
            Arrays.parallelSort(new String[] {"b", "a"}, 1, 2, (x, y) -> {
                throw new IllegalStateException("called");
            });
            return "not called";
        });
        // The array after a throw is unspecified, so it is not printed.
        for (int n : new int[] {2, 30, 20_000}) {
            Integer[] a = new Integer[n];
            for (int i = 0; i < n; i++) a[i] = n - i;
            thrown("comparator throws " + n, () -> {
                Arrays.parallelSort(a, (x, y) -> {
                    throw new IllegalStateException("compare");
                });
                return "ok";
            });
            thrown("comparator throws, range " + n, () -> {
                Arrays.parallelSort(a, 0, n, (x, y) -> {
                    throw new UnsupportedOperationException("compare range");
                });
                return "ok";
            });
        }
        t("compareTo throws", () -> {
            Comparable<?>[] a = {new Touchy(), new Touchy()};
            Arrays.parallelSort((Comparable[]) a);
            return "ok";
        });
    }

    static final class Touchy implements Comparable<Touchy> {
        @Override
        public int compareTo(Touchy other) {
            throw new IllegalStateException("compareTo");
        }
    }

    // Large enough that the JVM splits the work.
    static void large() {
        int n = 100_000;
        int[] a = new int[n];
        Arrays.parallelSetAll(a, i -> (int) ((i * 7919L + 13) % 100_003));
        Arrays.parallelSort(a);
        long sum = 0;
        for (int i = 0; i < n; i++) sum = sum * 31 + a[i];
        System.out.println("large int " + sum);
        Item[] items = new Item[20_000];
        Arrays.parallelSetAll(items, i -> new Item((i * 31) % 100, i));
        Arrays.parallelSort(items);
        long hash = 0;
        for (Item item : items) hash = hash * 31 + item.order();
        System.out.println("large stable " + hash + " " + items[0] + " " + items[items.length - 1]);
        Arrays.parallelSort(items, Comparator.comparingInt(Item::order));
        System.out.println("large back " + items[0] + " " + items[19_999]);
    }

    static void setAll() {
        for (int n : new int[] {0, 1, 5}) {
            t("set int " + n, () -> {
                int[] a = new int[n];
                Arrays.parallelSetAll(a, i -> i * i - 3);
                return Arrays.toString(a);
            });
            t("set long " + n, () -> {
                long[] a = new long[n];
                Arrays.parallelSetAll(a, i -> (long) i << 40);
                return Arrays.toString(a);
            });
            t("set double " + n, () -> {
                double[] a = new double[n];
                Arrays.parallelSetAll(a, i -> i / 4.0);
                return Arrays.toString(a);
            });
            t("set object " + n, () -> {
                String[] a = new String[n];
                Arrays.parallelSetAll(a, i -> "s" + i);
                return Arrays.toString(a);
            });
            // a null generator, for an empty array too
            t("null int generator " + n, () -> {
                Arrays.parallelSetAll(new int[n], (IntUnaryOperator) null);
                return "ok";
            });
            t("null long generator " + n, () -> {
                Arrays.parallelSetAll(new long[n], (IntToLongFunction) null);
                return "ok";
            });
            t("null double generator " + n, () -> {
                Arrays.parallelSetAll(new double[n], (IntToDoubleFunction) null);
                return "ok";
            });
            t("null object generator " + n, () -> {
                Arrays.parallelSetAll(new String[n], (IntFunction<String>) null);
                return "ok";
            });
        }
        t("null int array", () -> {
            Arrays.parallelSetAll((int[]) null, i -> i);
            return "ok";
        });
        t("null long array", () -> {
            Arrays.parallelSetAll((long[]) null, i -> i);
            return "ok";
        });
        t("null double array", () -> {
            Arrays.parallelSetAll((double[]) null, i -> i);
            return "ok";
        });
        t("null object array", () -> {
            Arrays.parallelSetAll((String[]) null, i -> "");
            return "ok";
        });
        t("null array and generator", () -> {
            Arrays.parallelSetAll((int[]) null, (IntUnaryOperator) null);
            return "ok";
        });
        thrown("wrong element type", () -> {
            Object[] a = new Integer[3];
            Arrays.parallelSetAll(a, i -> "s");
            return "ok";
        });
        // What the array holds after a throw is unspecified.
        thrown("int generator throws", () -> {
            Arrays.parallelSetAll(new int[4], i -> {
                if (i == 2) throw new IllegalStateException("int");
                return i;
            });
            return "ok";
        });
        thrown("long generator throws", () -> {
            Arrays.parallelSetAll(new long[4], i -> {
                if (i == 2) throw new UnsupportedOperationException("long");
                return i;
            });
            return "ok";
        });
        thrown("double generator throws", () -> {
            Arrays.parallelSetAll(new double[4], i -> {
                if (i == 2) throw new ArithmeticException("double");
                return i;
            });
            return "ok";
        });
        thrown("object generator throws an error", () -> {
            Arrays.parallelSetAll(new String[4], i -> {
                if (i == 2) throw new AssertionError("object");
                return "";
            });
            return "ok";
        });
        t("calls", () -> {
            AtomicInteger calls = new AtomicInteger();
            Arrays.parallelSetAll(new int[1000], i -> calls.incrementAndGet() * 0 + i);
            return calls.get();
        });
    }

    public static void main(String[] args) {
        primitives();
        objects();
        large();
        setAll();
        IntBinaryOperator sum = Integer::sum;
        int[] a = {3, 1, 2};
        Arrays.parallelSort(a);
        Arrays.parallelPrefix(a, sum);
        System.out.println(Arrays.toString(a));
    }
}
