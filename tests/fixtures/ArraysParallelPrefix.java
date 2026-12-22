import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.function.BinaryOperator;
import java.util.function.DoubleBinaryOperator;
import java.util.function.IntBinaryOperator;
import java.util.function.LongBinaryOperator;

/** Arrays.parallelPrefix: the order of the checks, the results and the array after a throw. */
public class ArraysParallelPrefix {
    static int calls;

    static void t(String label, Callable<Object> call) {
        try {
            System.out.println(label + " = " + call.call());
        } catch (Throwable e) {
            boolean helpful = e instanceof NullPointerException;
            System.out.println(label + " ! " + e.getClass().getName() + (helpful ? "" : ": " + e.getMessage()));
        }
    }

    static void ints() {
        IntBinaryOperator f = (x, y) -> x + y;
        IntBinaryOperator none = null;
        int[] nothing = null;
        t("int full", () -> { int[] r = new int[]{1, 2, 3, 4, 5}; Arrays.parallelPrefix(r, f); return Arrays.toString(r); });
        t("int range", () -> { int[] r = new int[]{1, 2, 3, 4, 5}; Arrays.parallelPrefix(r, 1, 4, f); return Arrays.toString(r); });
        t("int range all", () -> { int[] r = new int[]{1, 2, 3, 4, 5}; Arrays.parallelPrefix(r, 0, 5, f); return Arrays.toString(r); });
        t("int range empty", () -> { int[] r = new int[]{1, 2, 3, 4, 5}; Arrays.parallelPrefix(r, 2, 2, f); return Arrays.toString(r); });
        t("int range one", () -> { int[] r = new int[]{1, 2, 3, 4, 5}; Arrays.parallelPrefix(r, 2, 3, f); return Arrays.toString(r); });
        t("int range at end", () -> { int[] r = new int[]{1, 2, 3, 4, 5}; Arrays.parallelPrefix(r, 5, 5, f); return Arrays.toString(r); });
        t("int empty array", () -> { Arrays.parallelPrefix(new int[0], f); return "ok"; });
        t("int one element calls", () -> { calls = 0; Arrays.parallelPrefix(new int[1], (x, y) -> { calls++; return x; }); return calls; });
        t("int null array", () -> { Arrays.parallelPrefix(nothing, f); return "ok"; });
        t("int null function", () -> { Arrays.parallelPrefix(new int[]{1, 2, 3, 4, 5}, none); return "ok"; });
        t("int null function, empty array", () -> { Arrays.parallelPrefix(new int[0], none); return "ok"; });
        t("int null array and function", () -> { Arrays.parallelPrefix(nothing, none); return "ok"; });
        t("int range null array", () -> { Arrays.parallelPrefix(nothing, 0, 1, f); return "ok"; });
        t("int range null array, from > to", () -> { Arrays.parallelPrefix(nothing, 5, 1, f); return "ok"; });
        t("int range null array and function", () -> { Arrays.parallelPrefix(nothing, 5, 1, none); return "ok"; });
        t("int range null function", () -> { Arrays.parallelPrefix(new int[]{1, 2, 3, 4, 5}, 1, 3, none); return "ok"; });
        t("int range null function, empty range", () -> { Arrays.parallelPrefix(new int[]{1, 2, 3, 4, 5}, 1, 1, none); return "ok"; });
        t("int range null function, from > to", () -> { Arrays.parallelPrefix(new int[]{1, 2, 3, 4, 5}, 3, 1, none); return "ok"; });
        t("int range null function, out of range", () -> { Arrays.parallelPrefix(new int[]{1, 2, 3, 4, 5}, 0, 9, none); return "ok"; });
        t("int range from > to", () -> { Arrays.parallelPrefix(new int[]{1, 2, 3, 4, 5}, 3, 2, f); return "ok"; });
        t("int range from > to, both out", () -> { Arrays.parallelPrefix(new int[]{1, 2, 3, 4, 5}, 9, 8, f); return "ok"; });
        t("int range from > to, both negative", () -> { Arrays.parallelPrefix(new int[]{1, 2, 3, 4, 5}, -1, -2, f); return "ok"; });
        t("int range from < 0", () -> { Arrays.parallelPrefix(new int[]{1, 2, 3, 4, 5}, -1, 2, f); return "ok"; });
        t("int range to > length", () -> { Arrays.parallelPrefix(new int[]{1, 2, 3, 4, 5}, 0, 6, f); return "ok"; });
        t("int range from < 0, to > length", () -> { Arrays.parallelPrefix(new int[]{1, 2, 3, 4, 5}, -1, 9, f); return "ok"; });
        t("int range from and to > length", () -> { Arrays.parallelPrefix(new int[]{1, 2, 3, 4, 5}, 6, 7, f); return "ok"; });
        t("int range from = to > length", () -> { Arrays.parallelPrefix(new int[]{1, 2, 3, 4, 5}, 6, 6, f); return "ok"; });
        t("int range from = to < 0", () -> { Arrays.parallelPrefix(new int[]{1, 2, 3, 4, 5}, -1, -1, f); return "ok"; });
        t("int range checks before calls", () -> { calls = 0; try { Arrays.parallelPrefix(new int[]{1, 2, 3, 4, 5}, 1, 9, (x, y) -> { calls++; return x; }); } catch (RuntimeException e) { } return calls; });
        for (int n = 1; n <= 12; n++) {
            for (int k = 1; k <= Math.min(n, 5); k++) {
                int size = n;
                int stop = k;
                t("int throw n=" + n + " k=" + k, () -> {
                    int[] r = new int[size];
                    for (int i = 0; i < size; i++) {
                        r[i] = i + 1;
                    }
                    calls = 0;
                    try {
                        Arrays.parallelPrefix(r, (x, y) -> {
                            if (++calls == stop) {
                                throw new IllegalStateException("stop");
                            }
                            return x + y;
                        });
                    } catch (IllegalStateException e) {
                        return "thrown after " + calls + " calls: " + Arrays.toString(r);
                    }
                    return "no throw after " + calls + " calls: " + Arrays.toString(r);
                });
            }
        }
        t("int range throw", () -> {
            int[] r = new int[]{1, 2, 3, 4, 5};
            calls = 0;
            try {
                Arrays.parallelPrefix(r, 1, 5, (x, y) -> {
                    if (++calls == 3) {
                        throw new IllegalStateException("stop");
                    }
                    return x + y;
                });
            } catch (IllegalStateException e) {
                return calls + " " + Arrays.toString(r);
            }
            return "no throw";
        });
        t("int arguments", () -> {
            StringBuilder seen = new StringBuilder();
            int[] r = new int[]{1, 2, 3, 4, 5};
            Arrays.parallelPrefix(r, 0, 4, (x, y) -> { seen.append(x).append('|').append(y).append(' '); return x + y; });
            return seen + Arrays.toString(r);
        });
    }

    static void longs() {
        LongBinaryOperator f = (x, y) -> x * 3 + y;
        LongBinaryOperator none = null;
        long[] nothing = null;
        t("long full", () -> { long[] r = new long[]{1, 2, 3, 4, 5}; Arrays.parallelPrefix(r, f); return Arrays.toString(r); });
        t("long range", () -> { long[] r = new long[]{1, 2, 3, 4, 5}; Arrays.parallelPrefix(r, 1, 4, f); return Arrays.toString(r); });
        t("long range all", () -> { long[] r = new long[]{1, 2, 3, 4, 5}; Arrays.parallelPrefix(r, 0, 5, f); return Arrays.toString(r); });
        t("long range empty", () -> { long[] r = new long[]{1, 2, 3, 4, 5}; Arrays.parallelPrefix(r, 2, 2, f); return Arrays.toString(r); });
        t("long range one", () -> { long[] r = new long[]{1, 2, 3, 4, 5}; Arrays.parallelPrefix(r, 2, 3, f); return Arrays.toString(r); });
        t("long range at end", () -> { long[] r = new long[]{1, 2, 3, 4, 5}; Arrays.parallelPrefix(r, 5, 5, f); return Arrays.toString(r); });
        t("long empty array", () -> { Arrays.parallelPrefix(new long[0], f); return "ok"; });
        t("long one element calls", () -> { calls = 0; Arrays.parallelPrefix(new long[1], (x, y) -> { calls++; return x; }); return calls; });
        t("long null array", () -> { Arrays.parallelPrefix(nothing, f); return "ok"; });
        t("long null function", () -> { Arrays.parallelPrefix(new long[]{1, 2, 3, 4, 5}, none); return "ok"; });
        t("long null function, empty array", () -> { Arrays.parallelPrefix(new long[0], none); return "ok"; });
        t("long null array and function", () -> { Arrays.parallelPrefix(nothing, none); return "ok"; });
        t("long range null array", () -> { Arrays.parallelPrefix(nothing, 0, 1, f); return "ok"; });
        t("long range null array, from > to", () -> { Arrays.parallelPrefix(nothing, 5, 1, f); return "ok"; });
        t("long range null array and function", () -> { Arrays.parallelPrefix(nothing, 5, 1, none); return "ok"; });
        t("long range null function", () -> { Arrays.parallelPrefix(new long[]{1, 2, 3, 4, 5}, 1, 3, none); return "ok"; });
        t("long range null function, empty range", () -> { Arrays.parallelPrefix(new long[]{1, 2, 3, 4, 5}, 1, 1, none); return "ok"; });
        t("long range null function, from > to", () -> { Arrays.parallelPrefix(new long[]{1, 2, 3, 4, 5}, 3, 1, none); return "ok"; });
        t("long range null function, out of range", () -> { Arrays.parallelPrefix(new long[]{1, 2, 3, 4, 5}, 0, 9, none); return "ok"; });
        t("long range from > to", () -> { Arrays.parallelPrefix(new long[]{1, 2, 3, 4, 5}, 3, 2, f); return "ok"; });
        t("long range from > to, both out", () -> { Arrays.parallelPrefix(new long[]{1, 2, 3, 4, 5}, 9, 8, f); return "ok"; });
        t("long range from > to, both negative", () -> { Arrays.parallelPrefix(new long[]{1, 2, 3, 4, 5}, -1, -2, f); return "ok"; });
        t("long range from < 0", () -> { Arrays.parallelPrefix(new long[]{1, 2, 3, 4, 5}, -1, 2, f); return "ok"; });
        t("long range to > length", () -> { Arrays.parallelPrefix(new long[]{1, 2, 3, 4, 5}, 0, 6, f); return "ok"; });
        t("long range from < 0, to > length", () -> { Arrays.parallelPrefix(new long[]{1, 2, 3, 4, 5}, -1, 9, f); return "ok"; });
        t("long range from and to > length", () -> { Arrays.parallelPrefix(new long[]{1, 2, 3, 4, 5}, 6, 7, f); return "ok"; });
        t("long range from = to > length", () -> { Arrays.parallelPrefix(new long[]{1, 2, 3, 4, 5}, 6, 6, f); return "ok"; });
        t("long range from = to < 0", () -> { Arrays.parallelPrefix(new long[]{1, 2, 3, 4, 5}, -1, -1, f); return "ok"; });
        t("long range checks before calls", () -> { calls = 0; try { Arrays.parallelPrefix(new long[]{1, 2, 3, 4, 5}, 1, 9, (x, y) -> { calls++; return x; }); } catch (RuntimeException e) { } return calls; });
        for (int n = 1; n <= 12; n++) {
            for (int k = 1; k <= Math.min(n, 5); k++) {
                int size = n;
                int stop = k;
                t("long throw n=" + n + " k=" + k, () -> {
                    long[] r = new long[size];
                    for (int i = 0; i < size; i++) {
                        r[i] = i + 1;
                    }
                    calls = 0;
                    try {
                        Arrays.parallelPrefix(r, (x, y) -> {
                            if (++calls == stop) {
                                throw new IllegalStateException("stop");
                            }
                            return x * 3 + y;
                        });
                    } catch (IllegalStateException e) {
                        return "thrown after " + calls + " calls: " + Arrays.toString(r);
                    }
                    return "no throw after " + calls + " calls: " + Arrays.toString(r);
                });
            }
        }
        t("long range throw", () -> {
            long[] r = new long[]{1, 2, 3, 4, 5};
            calls = 0;
            try {
                Arrays.parallelPrefix(r, 1, 5, (x, y) -> {
                    if (++calls == 3) {
                        throw new IllegalStateException("stop");
                    }
                    return x * 3 + y;
                });
            } catch (IllegalStateException e) {
                return calls + " " + Arrays.toString(r);
            }
            return "no throw";
        });
        t("long arguments", () -> {
            StringBuilder seen = new StringBuilder();
            long[] r = new long[]{1, 2, 3, 4, 5};
            Arrays.parallelPrefix(r, 0, 4, (x, y) -> { seen.append(x).append('|').append(y).append(' '); return x * 3 + y; });
            return seen + Arrays.toString(r);
        });
    }

    static void doubles() {
        DoubleBinaryOperator f = (x, y) -> x + y / 2;
        DoubleBinaryOperator none = null;
        double[] nothing = null;
        t("double full", () -> { double[] r = new double[]{1.5, 2, 3, 4, -0.0}; Arrays.parallelPrefix(r, f); return Arrays.toString(r); });
        t("double range", () -> { double[] r = new double[]{1.5, 2, 3, 4, -0.0}; Arrays.parallelPrefix(r, 1, 4, f); return Arrays.toString(r); });
        t("double range all", () -> { double[] r = new double[]{1.5, 2, 3, 4, -0.0}; Arrays.parallelPrefix(r, 0, 5, f); return Arrays.toString(r); });
        t("double range empty", () -> { double[] r = new double[]{1.5, 2, 3, 4, -0.0}; Arrays.parallelPrefix(r, 2, 2, f); return Arrays.toString(r); });
        t("double range one", () -> { double[] r = new double[]{1.5, 2, 3, 4, -0.0}; Arrays.parallelPrefix(r, 2, 3, f); return Arrays.toString(r); });
        t("double range at end", () -> { double[] r = new double[]{1.5, 2, 3, 4, -0.0}; Arrays.parallelPrefix(r, 5, 5, f); return Arrays.toString(r); });
        t("double empty array", () -> { Arrays.parallelPrefix(new double[0], f); return "ok"; });
        t("double one element calls", () -> { calls = 0; Arrays.parallelPrefix(new double[1], (x, y) -> { calls++; return x; }); return calls; });
        t("double null array", () -> { Arrays.parallelPrefix(nothing, f); return "ok"; });
        t("double null function", () -> { Arrays.parallelPrefix(new double[]{1.5, 2, 3, 4, -0.0}, none); return "ok"; });
        t("double null function, empty array", () -> { Arrays.parallelPrefix(new double[0], none); return "ok"; });
        t("double null array and function", () -> { Arrays.parallelPrefix(nothing, none); return "ok"; });
        t("double range null array", () -> { Arrays.parallelPrefix(nothing, 0, 1, f); return "ok"; });
        t("double range null array, from > to", () -> { Arrays.parallelPrefix(nothing, 5, 1, f); return "ok"; });
        t("double range null array and function", () -> { Arrays.parallelPrefix(nothing, 5, 1, none); return "ok"; });
        t("double range null function", () -> { Arrays.parallelPrefix(new double[]{1.5, 2, 3, 4, -0.0}, 1, 3, none); return "ok"; });
        t("double range null function, empty range", () -> { Arrays.parallelPrefix(new double[]{1.5, 2, 3, 4, -0.0}, 1, 1, none); return "ok"; });
        t("double range null function, from > to", () -> { Arrays.parallelPrefix(new double[]{1.5, 2, 3, 4, -0.0}, 3, 1, none); return "ok"; });
        t("double range null function, out of range", () -> { Arrays.parallelPrefix(new double[]{1.5, 2, 3, 4, -0.0}, 0, 9, none); return "ok"; });
        t("double range from > to", () -> { Arrays.parallelPrefix(new double[]{1.5, 2, 3, 4, -0.0}, 3, 2, f); return "ok"; });
        t("double range from > to, both out", () -> { Arrays.parallelPrefix(new double[]{1.5, 2, 3, 4, -0.0}, 9, 8, f); return "ok"; });
        t("double range from > to, both negative", () -> { Arrays.parallelPrefix(new double[]{1.5, 2, 3, 4, -0.0}, -1, -2, f); return "ok"; });
        t("double range from < 0", () -> { Arrays.parallelPrefix(new double[]{1.5, 2, 3, 4, -0.0}, -1, 2, f); return "ok"; });
        t("double range to > length", () -> { Arrays.parallelPrefix(new double[]{1.5, 2, 3, 4, -0.0}, 0, 6, f); return "ok"; });
        t("double range from < 0, to > length", () -> { Arrays.parallelPrefix(new double[]{1.5, 2, 3, 4, -0.0}, -1, 9, f); return "ok"; });
        t("double range from and to > length", () -> { Arrays.parallelPrefix(new double[]{1.5, 2, 3, 4, -0.0}, 6, 7, f); return "ok"; });
        t("double range from = to > length", () -> { Arrays.parallelPrefix(new double[]{1.5, 2, 3, 4, -0.0}, 6, 6, f); return "ok"; });
        t("double range from = to < 0", () -> { Arrays.parallelPrefix(new double[]{1.5, 2, 3, 4, -0.0}, -1, -1, f); return "ok"; });
        t("double range checks before calls", () -> { calls = 0; try { Arrays.parallelPrefix(new double[]{1.5, 2, 3, 4, -0.0}, 1, 9, (x, y) -> { calls++; return x; }); } catch (RuntimeException e) { } return calls; });
        for (int n = 1; n <= 12; n++) {
            for (int k = 1; k <= Math.min(n, 5); k++) {
                int size = n;
                int stop = k;
                t("double throw n=" + n + " k=" + k, () -> {
                    double[] r = new double[size];
                    for (int i = 0; i < size; i++) {
                        r[i] = i + 1;
                    }
                    calls = 0;
                    try {
                        Arrays.parallelPrefix(r, (x, y) -> {
                            if (++calls == stop) {
                                throw new IllegalStateException("stop");
                            }
                            return x + y;
                        });
                    } catch (IllegalStateException e) {
                        return "thrown after " + calls + " calls: " + Arrays.toString(r);
                    }
                    return "no throw after " + calls + " calls: " + Arrays.toString(r);
                });
            }
        }
        t("double range throw", () -> {
            double[] r = new double[]{1.5, 2, 3, 4, -0.0};
            calls = 0;
            try {
                Arrays.parallelPrefix(r, 1, 5, (x, y) -> {
                    if (++calls == 3) {
                        throw new IllegalStateException("stop");
                    }
                    return x + y / 2;
                });
            } catch (IllegalStateException e) {
                return calls + " " + Arrays.toString(r);
            }
            return "no throw";
        });
        t("double arguments", () -> {
            StringBuilder seen = new StringBuilder();
            double[] r = new double[]{1.5, 2, 3, 4, -0.0};
            Arrays.parallelPrefix(r, 0, 4, (x, y) -> { seen.append(x).append('|').append(y).append(' '); return x + y / 2; });
            return seen + Arrays.toString(r);
        });
    }

    static void strings() {
        BinaryOperator<String> f = (x, y) -> x + y;
        BinaryOperator<String> none = null;
        String[] nothing = null;
        t("String full", () -> { String[] r = new String[]{"a", "b", "c", "d", "e"}; Arrays.parallelPrefix(r, f); return Arrays.toString(r); });
        t("String range", () -> { String[] r = new String[]{"a", "b", "c", "d", "e"}; Arrays.parallelPrefix(r, 1, 4, f); return Arrays.toString(r); });
        t("String range all", () -> { String[] r = new String[]{"a", "b", "c", "d", "e"}; Arrays.parallelPrefix(r, 0, 5, f); return Arrays.toString(r); });
        t("String range empty", () -> { String[] r = new String[]{"a", "b", "c", "d", "e"}; Arrays.parallelPrefix(r, 2, 2, f); return Arrays.toString(r); });
        t("String range one", () -> { String[] r = new String[]{"a", "b", "c", "d", "e"}; Arrays.parallelPrefix(r, 2, 3, f); return Arrays.toString(r); });
        t("String range at end", () -> { String[] r = new String[]{"a", "b", "c", "d", "e"}; Arrays.parallelPrefix(r, 5, 5, f); return Arrays.toString(r); });
        t("String empty array", () -> { Arrays.parallelPrefix(new String[0], f); return "ok"; });
        t("String one element calls", () -> { calls = 0; Arrays.parallelPrefix(new String[1], (x, y) -> { calls++; return x; }); return calls; });
        t("String null array", () -> { Arrays.parallelPrefix(nothing, f); return "ok"; });
        t("String null function", () -> { Arrays.parallelPrefix(new String[]{"a", "b", "c", "d", "e"}, none); return "ok"; });
        t("String null function, empty array", () -> { Arrays.parallelPrefix(new String[0], none); return "ok"; });
        t("String null array and function", () -> { Arrays.parallelPrefix(nothing, none); return "ok"; });
        t("String range null array", () -> { Arrays.parallelPrefix(nothing, 0, 1, f); return "ok"; });
        t("String range null array, from > to", () -> { Arrays.parallelPrefix(nothing, 5, 1, f); return "ok"; });
        t("String range null array and function", () -> { Arrays.parallelPrefix(nothing, 5, 1, none); return "ok"; });
        t("String range null function", () -> { Arrays.parallelPrefix(new String[]{"a", "b", "c", "d", "e"}, 1, 3, none); return "ok"; });
        t("String range null function, empty range", () -> { Arrays.parallelPrefix(new String[]{"a", "b", "c", "d", "e"}, 1, 1, none); return "ok"; });
        t("String range null function, from > to", () -> { Arrays.parallelPrefix(new String[]{"a", "b", "c", "d", "e"}, 3, 1, none); return "ok"; });
        t("String range null function, out of range", () -> { Arrays.parallelPrefix(new String[]{"a", "b", "c", "d", "e"}, 0, 9, none); return "ok"; });
        t("String range from > to", () -> { Arrays.parallelPrefix(new String[]{"a", "b", "c", "d", "e"}, 3, 2, f); return "ok"; });
        t("String range from > to, both out", () -> { Arrays.parallelPrefix(new String[]{"a", "b", "c", "d", "e"}, 9, 8, f); return "ok"; });
        t("String range from > to, both negative", () -> { Arrays.parallelPrefix(new String[]{"a", "b", "c", "d", "e"}, -1, -2, f); return "ok"; });
        t("String range from < 0", () -> { Arrays.parallelPrefix(new String[]{"a", "b", "c", "d", "e"}, -1, 2, f); return "ok"; });
        t("String range to > length", () -> { Arrays.parallelPrefix(new String[]{"a", "b", "c", "d", "e"}, 0, 6, f); return "ok"; });
        t("String range from < 0, to > length", () -> { Arrays.parallelPrefix(new String[]{"a", "b", "c", "d", "e"}, -1, 9, f); return "ok"; });
        t("String range from and to > length", () -> { Arrays.parallelPrefix(new String[]{"a", "b", "c", "d", "e"}, 6, 7, f); return "ok"; });
        t("String range from = to > length", () -> { Arrays.parallelPrefix(new String[]{"a", "b", "c", "d", "e"}, 6, 6, f); return "ok"; });
        t("String range from = to < 0", () -> { Arrays.parallelPrefix(new String[]{"a", "b", "c", "d", "e"}, -1, -1, f); return "ok"; });
        t("String range checks before calls", () -> { calls = 0; try { Arrays.parallelPrefix(new String[]{"a", "b", "c", "d", "e"}, 1, 9, (x, y) -> { calls++; return x; }); } catch (RuntimeException e) { } return calls; });
        for (int n = 1; n <= 12; n++) {
            for (int k = 1; k <= Math.min(n, 5); k++) {
                int size = n;
                int stop = k;
                t("String throw n=" + n + " k=" + k, () -> {
                    String[] r = new String[size];
                    for (int i = 0; i < size; i++) {
                        r[i] = "" + (char) ('a' + i);
                    }
                    calls = 0;
                    try {
                        Arrays.parallelPrefix(r, (x, y) -> {
                            if (++calls == stop) {
                                throw new IllegalStateException("stop");
                            }
                            return x + y;
                        });
                    } catch (IllegalStateException e) {
                        return "thrown after " + calls + " calls: " + Arrays.toString(r);
                    }
                    return "no throw after " + calls + " calls: " + Arrays.toString(r);
                });
            }
        }
        t("String range throw", () -> {
            String[] r = new String[]{"a", "b", "c", "d", "e"};
            calls = 0;
            try {
                Arrays.parallelPrefix(r, 1, 5, (x, y) -> {
                    if (++calls == 3) {
                        throw new IllegalStateException("stop");
                    }
                    return x + y;
                });
            } catch (IllegalStateException e) {
                return calls + " " + Arrays.toString(r);
            }
            return "no throw";
        });
        t("String arguments", () -> {
            StringBuilder seen = new StringBuilder();
            String[] r = new String[]{"a", "b", "c", "d", "e"};
            Arrays.parallelPrefix(r, 0, 4, (x, y) -> { seen.append(x).append('|').append(y).append(' '); return x + y; });
            return seen + Arrays.toString(r);
        });
    }

    static void objects() {
        BinaryOperator<Integer> add = (x, y) -> x + y;
        t("null element", () -> { Integer[] r = {1, null, 3}; Arrays.parallelPrefix(r, add); return Arrays.toString(r); });
        t("null result", () -> { Integer[] r = {1, 2, 3}; Arrays.parallelPrefix(r, (x, y) -> null); return Arrays.toString(r); });
        t("null elements, function copes", () -> { String[] r = {null, "b", null}; Arrays.parallelPrefix(r, (x, y) -> x + "/" + y); return Arrays.toString(r); });
        t("store check", () -> { Object[] r = new Integer[] {1, 2, 3}; Arrays.parallelPrefix(r, (x, y) -> "s"); return Arrays.toString(r); });
        t("store check after a result", () -> {
            Object[] r = new Number[] {1, 2, 3, 4};
            calls = 0;
            try {
                Arrays.parallelPrefix(r, (x, y) -> ++calls == 2 ? "s" : y);
            } catch (ArrayStoreException e) {
                return calls + " " + Arrays.toString(r);
            }
            return "no throw";
        });
        t("subtype array", () -> { Integer[] r = {1, 2, 3}; Arrays.parallelPrefix(r, Integer::sum); return Arrays.toString(r); });
    }

    public static void main(String[] args) {
        ints();
        longs();
        doubles();
        strings();
        objects();
    }
}
