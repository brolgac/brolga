import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;

public class GuessedIterators {
    static class Counted extends ArrayList<Integer> {
        int calls;

        @Override
        public Iterator<Integer> iterator() {
            System.out.println("iterator " + ++calls);
            if (calls == 3) throw new IllegalStateException();
            return List.of(7, 8).iterator();
        }
    }

    static long sum(List<Integer> list) {
        long total = 0;
        for (Integer x : list) total += x;
        return total;
    }

    static int first(Collection<Integer> list) {
        int index = 0;
        for (Integer x : list) {
            if (x > 1) return index;
            index++;
        }
        return -1;
    }

    static int prefix(Iterable<Integer> list) {
        int total = 0;
        for (Integer x : list) {
            if (x == 3) break;
            total += x;
        }
        return total;
    }

    static void change(List<Integer> list, boolean grow) {
        for (Integer x : list) {
            System.out.println(x);
            if (grow) list.add(x);
            else if (x == 2) throw new IllegalArgumentException();
        }
    }

    static void remove(List<Integer> list) {
        Iterator<Integer> it = list.iterator();
        while (it.hasNext()) {
            if (it.next() == 2) it.remove();
        }
    }

    static int after(List<Integer> list) {
        Iterator<Integer> it = list.iterator();
        while (it.hasNext()) {
            if (it.next() == 2) break;
        }
        return it.hasNext() ? it.next() : -1;
    }

    static int pairs(List<Integer> a, List<Integer> b) {
        int total = 0;
        for (int x : a) {
            for (int y : b) total = total * 31 + x * y;
        }
        return total;
    }

    static void trace(RuntimeException e) {
        System.out.println(e.getClass().getName());
        for (StackTraceElement frame : e.getStackTrace()) {
            if (frame.getClassName().startsWith("GuessedIterators")) {
                System.out.println(frame.getMethodName() + " " + frame.getLineNumber());
            }
        }
    }

    public static void main(String[] args) {
        List<Integer> values = List.of(1, 2, 3, 4);
        List<Integer> array = new ArrayList<>(values);
        Counted counted = new Counted();
        for (List<Integer> list : List.of(array, new LinkedList<>(values), values, new ArrayList<Integer>())) {
            System.out.println(sum(list));
            System.out.println(first(list));
            System.out.println(prefix(list));
            System.out.println(after(list));
            System.out.println(pairs(list, list));
            System.out.println(pairs(list, array));
            try {
                change(list, false);
            } catch (RuntimeException e) {
                trace(e);
            }
        }
        try {
            sum(null);
        } catch (RuntimeException e) {
            trace(e);
        }
        try {
            change(array, true);
        } catch (RuntimeException e) {
            trace(e);
        }
        remove(array);
        System.out.println(array);
        try {
            System.out.println(sum(counted));
            System.out.println(first(counted));
            System.out.println(prefix(counted));
        } catch (RuntimeException e) {
            trace(e);
        }
    }
}
