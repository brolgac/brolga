/** Accessor boundaries must not hide a loop bound, or turn a guessed relation into a fact. */
public class LoopListVersions {
    static final class Span {
        final int[] array;
        final int limit;
        Span(int[] array, int limit) { this.array = array; this.limit = limit; }
        int size() { return limit; }
        int get(int i) { return array[i]; }
    }
    static int scan(Span a, int start) {
        int ignored = a.size();
        int sum = 0;
        for (int i = start; i < a.size(); i++) sum += a.get(i);
        return sum + ignored;
    }
    static int stride(Span a, int start) {
        int ignored = a.size();
        int sum = 0;
        for (int i = start; i < a.size(); i += Integer.MAX_VALUE) sum += a.get(i);
        return sum + ignored;
    }
    static int inclusive(Span a, int start) {
        int ignored = a.size();
        int sum = 0;
        for (int i = start; i <= a.size(); i++) sum += a.get(i);
        return sum + ignored;
    }
    static int descending(Span a, int start, boolean strict) {
        int ignored = a.size();
        int sum = 0;
        if (strict) {
            for (int i = start; i > a.size(); i--) sum += a.get(i);
        } else {
            for (int i = start; i >= a.size(); i--) sum += a.get(i);
        }
        return sum + ignored;
    }
    static int paired(Span a, Span b) {
        int ignored = a.size() + b.size();
        int sum = 0;
        for (int i = 0; i < a.size(); i++) sum += a.get(i) + b.get(i);
        return sum + ignored;
    }
    static int changes(Span a, Span b) {
        int sum = 0;
        for (int i = 0; i < a.size(); i++) {
            sum += a.get(i);
            a = b;
        }
        return sum;
    }
    static int offset(int[] a, int n) {
        int sum = 0;
        for (int i = 0; i < n; i++) sum += a[i + 1];
        return sum;
    }
    static int earlyRead(int[] a, int n) {
        int sum = 0;
        for (int i = 0;; i++) {
            int value = a[i];
            if (i >= n) return sum + value;
            sum += value;
        }
    }
    static int counterChanges(int[] a, int n) {
        int sum = 0;
        for (int i = 0; i < n; i++) {
            sum += a[i];
            if (i == 1) i = -2;
        }
        return sum;
    }
    static int downhill(int[] a, int n) {
        int sum = 0;
        for (int i = 0; i < n; i--) sum += a[i];
        return sum;
    }
    static int arrayChanges(int[] a, int n) {
        int[] target = a;
        int sum = 0;
        for (int i = 0; i < n; i++) {
            sum += target[i];
            if (i == 0) target = new int[0];
        }
        return sum;
    }
    static int boundChanges(int[] a, int n) {
        int sum = 0;
        for (int i = 0; i < n; i++) {
            sum += a[i];
            if (i == 0) n += 3;
        }
        return sum;
    }
    static final class Bound {
        int limit;
        Bound(int limit) { this.limit = limit; }
    }
    static int mutableBound(int[] a, Bound bound) {
        int sum = 0;
        for (int i = 0; i < bound.limit; i++) {
            sum += a[i];
            if (i == 0) bound.limit += 3;
        }
        return sum;
    }
    static int choose(boolean take, int n, int m) {
        if (take) return n;
        return m;
    }
    static int selectedBound(int[] a, int n, int m, boolean choose) {
        int bound = choose(choose, n, m);
        int sum = 0;
        for (int i = 0; i < bound; i++) sum += a[i];
        return sum;
    }
    // The method starts with the outer loop, so its first block is entered by the caller and by the loop.
    static void firstBlock(int[] a, int n) {
        do {
            for (int i = 0; i < n; i++) a[i] += n;
            n = 2 - n;
        } while (n > 0 && a[0] < 40);
    }
    static final class Own {
        final int[] array;
        Own(int[] array) { this.array = array; }
        int size() { return array.length; }
        int get(int i) { return array[i]; }
        void set(int i, int value) { array[i] = value; }
    }
    static int writes(Span a, int by) {
        int ignored = a.size();
        for (int i = 0; i < a.size(); i++) a.array[i] = a.get(i) + by;
        return ignored;
    }
    static int nested(Own a, Own b) {
        int sum = 0;
        for (int i = 0; i < a.size(); i++) {
            for (int k = 0; k < b.size(); k++) {
                sum += a.get(i) * b.get(k);
                b.set(k, sum);
            }
        }
        return sum;
    }
    static int nestedSpans(Span a, Span b) {
        int sum = 0;
        for (int i = 0; i < a.size(); i++) {
            for (int k = 0; k < b.size(); k++) {
                sum += a.get(i) * b.get(k);
                b.array[k] = sum;
            }
        }
        return sum;
    }
    static int down(Span a, int start, int step) {
        int ignored = a.size();
        int sum = 0;
        if (step == 2) {
            for (int i = start; i >= a.size(); i -= 2) sum += a.get(i);
        } else if (step == Integer.MAX_VALUE) {
            for (int i = start; i >= a.size(); i -= Integer.MAX_VALUE) sum += a.get(i);
        } else {
            for (int i = start; i >= a.size(); i -= Integer.MIN_VALUE) sum += a.get(i);
        }
        return sum + ignored;
    }
    static int handled(Span a, int stop) {
        int sum = 0;
        int last = -1;
        try {
            for (int i = 0; i < a.size(); i++) {
                last = i;
                if (a.get(i) == stop) break;
                if (a.get(i) == stop + 1) return -sum;
                sum += 100 / (a.get(i) - 4);
            }
        } catch (ArithmeticException | IndexOutOfBoundsException e) {
            return 1000 * last + sum;
        }
        return 100 * last + sum;
    }
    static final class Counting {
        final int[] array;
        final int limit;
        int asked;
        Counting(int[] array, int limit) { this.array = array; this.limit = limit; }
        int size() {
            if (++asked == 3) throw new IllegalStateException();
            return limit;
        }
        int get(int i) { return array[i]; }
    }
    static int asks(Counting a) {
        int sum = 0;
        for (int i = 0; i < a.size(); i++) sum += a.get(i);
        return sum;
    }
    static void more() {
        for (int length = 0; length <= 4; length++) {
            for (int n = -1; n <= 5; n++) {
                int[] array = new int[length];
                for (int i = 0; i < length; i++) array[i] = i + 2;
                Span span = new Span(array, n);
                Counting counting = new Counting(array, n);
                for (int form = 0; form < 11; form++) {
                    try {
                        System.out.println(switch (form) {
                            case 0 -> handled(span, 3);
                            case 1 -> handled(span, 9);
                            case 2 -> handled(span, 2);
                            case 3 -> down(span, 3, 2);
                            case 4 -> down(span, 3, Integer.MAX_VALUE);
                            case 5 -> down(span, 3, Integer.MIN_VALUE);
                            case 6 -> asks(counting);
                            case 7 -> writes(span, n);
                            case 8 -> nested(new Own(array), new Own(new int[] {1, n}));
                            case 9 -> nestedSpans(span, new Span(new int[] {1, n}, 1 + (n & 3)));
                            default -> { firstBlock(array, n); yield n; }
                        });
                    } catch (RuntimeException e) {
                        System.out.println(e.getClass().getName());
                    }
                }
                System.out.println(java.util.Arrays.toString(array) + " " + counting.asked);
            }
        }
    }
    public static void main(String[] args) {
        more();
        for (int length = 0; length <= 3; length++) {
            int[] array = new int[length];
            for (int i = 0; i < length; i++) array[i] = i + 3;
            for (int n = -1; n <= 4; n++) {
                for (int form = 0; form < 9; form++) {
                    try {
                        System.out.println(switch (form) {
                            case 0 -> offset(array, n);
                            case 1 -> earlyRead(array, n);
                            case 2 -> counterChanges(array, n);
                            case 3 -> downhill(array, n);
                            case 4 -> boundChanges(array, n);
                            case 5 -> arrayChanges(array, n);
                            case 6 -> mutableBound(array, new Bound(n));
                            case 7 -> selectedBound(array, n, n + 1, true);
                            default -> selectedBound(array, n, n + 1, false);
                        });
                    } catch (RuntimeException e) {
                        System.out.println(e.getClass().getName());
                    }
                }
            }
            for (int limit : new int[] {-2, -1, 0, 1, 2, 3, 4, Integer.MAX_VALUE}) {
                Span span = new Span(array, limit);
                for (int other = 0; other <= 3; other++) {
                    try { System.out.println(paired(span, new Span(new int[other], other))); }
                    catch (RuntimeException e) { System.out.println(e.getClass().getName()); }
                }
                for (int start : new int[] {-1, 0, 1, 2, Integer.MAX_VALUE - 1, Integer.MAX_VALUE}) {
                    for (int form = 0; form < 6; form++) {
                        try {
                            System.out.println(switch (form) {
                                case 0 -> scan(span, start);
                                case 1 -> stride(span, start);
                                case 2 -> inclusive(span, start);
                                case 3 -> descending(span, start, false);
                                case 4 -> descending(span, start, true);
                                default -> changes(span, new Span(new int[0], limit));
                            });
                        } catch (RuntimeException e) {
                            System.out.println(e.getClass().getName());
                        }
                    }
                }
            }
        }
        try { System.out.println(scan(null, 0)); }
        catch (RuntimeException e) { System.out.println(e.getClass().getName()); }
        try { System.out.println(scan(new Span(null, 1), 0)); }
        catch (RuntimeException e) { System.out.println(e.getClass().getName()); }
    }
}
