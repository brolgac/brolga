import java.util.ArrayList;

/** Guard facts must respect counter overflow, changing lists, casts and exception paths. */
public class ListLoopChecks {
    static final class Item {
        final int value;
        Item(int value) { this.value = value; }
    }
    static int finished;
    static ArrayList<Object> items(int kind) {
        if (kind == 4) return null;
        ArrayList<Object> a = new ArrayList<>();
        if (kind != 1) {
            a.add(new Item(3));
            a.add(kind == 2 ? null : kind == 3 ? "wrong" : new Item(5));
            a.add(new Item(8));
        }
        return a;
    }
    static int unit(ArrayList<Object> a) {
        int s = 0;
        for (int i = 0; i < a.size(); i++) {
            if (i < 0) throw new IllegalStateException();
            if (i >= a.size()) throw new IllegalArgumentException();
            s += ((Item) a.get(i)).value;
        }
        return s;
    }
    static int byTwo(ArrayList<Object> a) {
        int s = 0;
        for (int i = 0; i < a.size(); i += 2) {
            if (i < 0) throw new IllegalStateException();
            s += ((Item) a.get(i)).value;
        }
        return s;
    }
    static int down(ArrayList<Object> a) {
        int s = 0;
        for (int i = a.size() - 1; i >= 0; i--) s += ((Item) a.get(i)).value;
        return s;
    }
    static int whiles(ArrayList<Object> a) {
        int s = 0, i = 0;
        while (i < a.size()) {
            if (i < 0) throw new IllegalStateException();
            s += ((Item) a.get(i++)).value;
        }
        i = 0;
        do {
            if (i < 0) throw new IllegalStateException();
            s += ((Item) a.get(i++)).value;
        } while (i < a.size());
        return s;
    }
    static int enhanced(ArrayList<Object> a) {
        int s = 0;
        for (Object value : a) s += ((Item) value).value;
        return s;
    }
    static int finallyCounter(ArrayList<Object> a) {
        int s = 0;
        for (int i = 0; i < a.size();) {
            try { s += ((Item) a.get(i)).value; }
            finally { i++; }
        }
        return s;
    }
    static int wide(ArrayList<Object> a) {
        int s = 0;
        for (long i = 0; i < a.size(); i++) {
            if (i < 0) throw new IllegalStateException();
            s += ((Item) a.get((int) i)).value;
        }
        for (char i = 0; i < a.size(); i++) s += ((Item) a.get(i)).value;
        for (short i = 0; i < a.size(); i++) s += ((Item) a.get(i)).value;
        for (byte i = 0; i < a.size(); i++) s += ((Item) a.get(i)).value;
        return s;
    }
    static int changes(ArrayList<Object> a, boolean grow) {
        int s = 0;
        for (int i = 0; i < a.size(); i++) {
            if (i == 0) {
                if (grow) a.add(new Item(9));
                else a.clear();
            }
            s += ((Item) a.get(i)).value;
        }
        return s;
    }
    static int arrays(int[] a, int n) {
        int s = 0;
        for (int i = 0; i < n; i++) {
            if (i < 0) throw new IllegalStateException();
            if (i >= n) throw new IllegalArgumentException();
            s += a[i];
        }
        return s;
    }
    static int predicates(int[] a, int n) {
        int s = 0;
        for (int i = 0; i < n; i++) {
            int flags = 0;
            if (i < n) flags |= 1;
            if (i <= n) flags |= 2;
            if (i > n) flags |= 4;
            if (i >= n) flags |= 8;
            if (i == n) flags |= 16;
            if (i != n) flags |= 32;
            if (n > i) flags |= 64;
            if (n >= i) flags |= 128;
            if (n < i) flags |= 256;
            if (n <= i) flags |= 512;
            if (n == i) flags |= 1024;
            if (n != i) flags |= 2048;
            s += a[i] + flags;
        }
        return s;
    }
    static int wraps(int[] a) {
        int s = 0, i = Integer.MAX_VALUE - 1;
        for (int steps = 0; steps < 3; steps++) {
            if (i < 0) s += a[0];
            i++;
        }
        return s;
    }
    static int widths(int[] a) {
        int s = 0, steps = 0;
        for (byte i = 126; steps < 3; i++, steps++) if (i < 0) s += a[0];
        steps = 0;
        for (short i = 32766; steps < 3; i++, steps++) if (i < 0) s += a[0];
        steps = 0;
        for (char i = 65534; steps < 3; i++, steps++) s = s * 31 + i;
        steps = 0;
        for (long i = Long.MAX_VALUE - 1; steps < 3; i++, steps++) if (i < 0) s += a[0];
        steps = 0;
        for (float i = -1; steps < 3; i++, steps++) if (i < 0) s += a[0];
        steps = 0;
        for (double i = -1; steps < 3; i++, steps++) if (i < 0) s += a[0];
        return s;
    }
    static int negative(int[] a) {
        int s = 0;
        for (int i = -1; i < 2; i++) {
            if (i < 0) s += a[0];
        }
        return s;
    }
    static int unusualSteps(int[] a, int step) {
        int i = Integer.MAX_VALUE - 1, s = 0;
        for (int n = 0; n < 4; n++) {
            if (i < 0) s += a[0];
            i += step;
        }
        return s;
    }
    static void probe(int kind, int form) {
        try {
            ArrayList<Object> a = items(kind);
            int v = switch (form) {
                case 0 -> unit(a);
                case 1 -> byTwo(a);
                case 2 -> down(a);
                case 3 -> whiles(a);
                case 4 -> changes(a, true);
                case 5 -> changes(a, false);
                case 6 -> enhanced(a);
                case 7 -> finallyCounter(a);
                default -> wide(a);
            };
            System.out.println(v);
        } catch (RuntimeException e) {
            System.out.println(e.getClass().getName());
        } finally {
            System.out.println(++finished);
        }
    }
    public static void main(String[] args) {
        for (int k = 0; k < 5; k++) for (int f = 0; f < 9; f++) probe(k, f);
        int[] a = {3, 5, 8};
        for (int n = -1; n <= 4; n++) {
            try {
                System.out.println(arrays(a, n));
                System.out.println(predicates(a, n));
            }
            catch (RuntimeException e) { System.out.println(e.getClass().getName()); }
            finally { System.out.println(++finished); }
        }
        System.out.println(wraps(a));
        System.out.println(widths(a));
        System.out.println(negative(a));
        for (int step : new int[] {0, 1, 2, -1, -2}) System.out.println(unusualSteps(a, step));
    }
}
