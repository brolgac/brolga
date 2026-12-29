import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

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
        if (a.size() == 0) return 0;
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
    static int generic(List<Object> a) {
        int s = 0;
        for (int i = 0; i < a.size(); i++) s += ((Item) a.get(i)).value;
        return s;
    }
    /** Its list is private and always an ArrayList, so the calls of the interface are copied in. */
    static final class Shelf {
        private final List<Item> items = new ArrayList<>();
        int total() {
            int s = 0;
            for (int i = 0; i < items.size(); i++) s += items.get(i).value;
            return s;
        }
        /** The size in the loop's test is an old one once the list has shrunk. */
        int shrinks(int at) {
            int s = 0;
            for (int i = 0; i < items.size(); i++) {
                if (i == at) items.removeLast();
                s = s * 31 + items.get(i).value;
            }
            return s;
        }
        /** The limit is the size on one path only. */
        int chosen(boolean whole, int other) {
            int limit = whole ? items.size() : other;
            int s = 0;
            for (int i = 0; i < limit; i++) s += items.get(i).value;
            return s;
        }
    }
    static void shelves() {
        for (int count = 0; count < 4; count++) {
            for (int form = 0; form < 7; form++) {
                var shelf = new Shelf();
                for (int i = 0; i < count; i++) shelf.items.add(i == 2 ? null : new Item(i + 3));
                try {
                    System.out.println(switch (form) {
                        case 0 -> shelf.total();
                        case 1 -> shelf.shrinks(0);
                        case 2 -> shelf.shrinks(1);
                        case 3 -> shelf.chosen(true, 9);
                        case 4 -> shelf.chosen(false, 1);
                        case 5 -> shelf.chosen(false, 3);
                        default -> shelf.chosen(false, -1);
                    });
                } catch (RuntimeException e) {
                    System.out.println(e.getClass().getName());
                }
            }
        }
    }
    static void kinds() {
        Object[] values = {new Item(3), new Item(5), new Item(8)};
        List<Object> original = Arrays.asList(values);
        List<List<Object>> lists = List.of(
            new ArrayList<>(original), new LinkedList<>(original), new Vector<>(original),
            new CopyOnWriteArrayList<>(original), original, List.copyOf(original),
            Collections.unmodifiableList(new ArrayList<>(original)),
            Collections.synchronizedList(new ArrayList<>(original)),
            Collections.checkedList(new ArrayList<>(original), Object.class),
            new ArrayList<>(original).subList(0, 2), new ArrayList<>(original).reversed(),
            Collections.emptyList(), Collections.singletonList(values[0]));
        for (List<Object> list : lists) {
            System.out.println(generic(list));
        }
    }
    public static void main(String[] args) {
        for (int k = 0; k < 5; k++) for (int f = 0; f < 9; f++) probe(k, f);
        kinds();
        shelves();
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
