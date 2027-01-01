import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.Vector;

/** Calls of {@code get} and {@code size} in loops that receive lists of every kind, and null. */
public class GuessedLists {
    record Holder(List<Object> list) {}

    /** Answers in its own way. */
    static class Counting extends ArrayList<Object> {
        int asked;

        Counting(Collection<?> from) {
            super(from);
        }

        @Override
        public Object get(int index) {
            asked++;
            return super.get(index);
        }

        @Override
        public int size() {
            asked += 100;
            return super.size();
        }
    }

    /** A subclass that leaves both methods as they are. */
    static class Named extends ArrayList<Object> {
        Named(Collection<?> from) {
            super(from);
        }
    }

    /** No relation of {@code ArrayList}. */
    static class Squares extends AbstractList<Object> {
        @Override
        public Object get(int index) {
            return index * index;
        }

        @Override
        public int size() {
            return 4;
        }
    }

    static class Failing extends Squares {
        int calls;

        @Override
        public int size() {
            System.out.println("size " + ++calls);
            if (calls == 2) throw new IllegalStateException();
            return super.size();
        }

        @Override
        public Object get(int index) {
            System.out.println("get " + index);
            return super.get(index);
        }
    }

    static int sum(List<?> list, int limit) {
        int total = 0;
        for (int i = 0; i < limit && i < list.size(); i++) {
            Object value = list.get(i);
            if (value == null) list.clear();
            else total += (Integer) value;
        }
        return total;
    }

    static void run(List<?> list, int limit) {
        try {
            System.out.println(sum(list, limit));
        } catch (RuntimeException e) {
            System.out.println(e.getClass().getName());
            for (StackTraceElement frame : e.getStackTrace()) {
                System.out.println(frame.getMethodName() + " " + frame.getLineNumber());
            }
        }
    }

    static int alternating(List<Integer> a, List<Integer> b) {
        int total = 0;
        for (int i = 0; i < 4; i++) {
            List<Integer> list = (i & 1) == 0 ? a : b;
            total += list.size() + list.get(i);
        }
        return total;
    }

    static String parameter(List<Object> list) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < list.size(); i++) out.append(list.get(i)).append(' ');
        return out.toString();
    }

    static String throughAbstractList(AbstractList<Object> list) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < list.size(); i++) out.append(list.get(i)).append(' ');
        return out.toString();
    }

    static String throughArrayList(ArrayList<Object> list) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < list.size(); i++) out.append(list.get(i)).append(' ');
        return out.toString();
    }

    static String component(Holder holder) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < holder.list().size(); i++) out.append(holder.list().get(i)).append(' ');
        return out.toString();
    }

    /** The kind changes from one round to the next. */
    static String mixed(List<List<Object>> lists, int index) {
        StringBuilder out = new StringBuilder();
        for (List<Object> list : lists) out.append(list.get(index)).append(' ');
        return out.toString();
    }

    static int sizes(Collection<?>[] all) {
        int sum = 0;
        for (Collection<?> one : all) sum = sum * 10 + one.size();
        return sum;
    }

    /** Each index in turn, so that some are outside. */
    static String around(List<Object> list) {
        StringBuilder out = new StringBuilder();
        for (int i = -1; i <= 5; i++) out.append(one(list, i)).append("; ");
        return out.toString();
    }

    private static Object one(List<Object> list, int index) {
        try {
            return element(list, index);
        } catch (IndexOutOfBoundsException e) {
            return "outside";
        }
    }

    private static Object element(List<Object> list, int index) {
        Object last = null;
        for (int i = 0; i < 2; i++) last = list.get(index);
        return last;
    }

    /** The list grows and shrinks between the calls. */
    static String changing(List<Object> list) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            Object value = list.get(i);
            out.append(value).append(' ');
            if (i == 1) list.add("grown");
            if (i == 2) list.remove(0);
            if (i == 3) list.set(i, "set");
        }
        return out + list.toString();
    }

    public static void main(String[] args) {
        run(null, 0);
        run(null, 1);
        run(new Failing(), 4);
        run(new ArrayList<>(Arrays.asList(1, null, 3)), 4);
        run(List.of(1, "two", 3), 4);
        run(new ArrayList<>(List.of(1, "two", 3)), 4);
        System.out.println(alternating(new ArrayList<>(List.of(1, 2, 3, 4)), Arrays.asList(5, 6, 7, 8, 9)));
        List<Object> values = List.of("a", 2, 'c', 4L);
        Counting counting = new Counting(values);
        List<List<Object>> all = new ArrayList<>();
        all.add(new ArrayList<>(values));
        all.add(new Named(values));
        all.add(counting);
        all.add(values);
        all.add(new LinkedList<>(values));
        all.add(new Vector<>(values));
        all.add(Arrays.asList(values.toArray()));
        all.add(new ArrayList<>(values).subList(0, 4));
        all.add(Collections.unmodifiableList(new ArrayList<>(values)));
        all.add(Collections.synchronizedList(new ArrayList<>(values)));
        all.add(Collections.nCopies(4, "same"));
        all.add(new Squares());
        for (List<Object> list : all) {
            System.out.println(parameter(list) + "| " + component(new Holder(list)) + "| " + around(list));
        }
        // The classes behind List.of and the wrappers are not documented, so only these are narrowed.
        for (AbstractList<Object> list : List.of(new ArrayList<>(values), new Named(values), counting, new LinkedList<>(values), new Vector<>(values), new Squares())) {
            System.out.println(throughAbstractList(list));
            if (list instanceof ArrayList<Object> narrower) System.out.println(throughArrayList(narrower));
        }
        for (int i = 0; i < 4; i++) System.out.println(mixed(all, i));
        System.out.println(counting.asked);
        System.out.println(sizes(all.toArray(Collection<?>[]::new)));
        System.out.println(parameter(new ArrayList<>()) + parameter(List.of()) + "empty");
        System.out.println(changing(new ArrayList<>(values)));
        System.out.println(changing(new LinkedList<>(values)));
        all.add(null);
        try {
            mixed(all, 0);
        } catch (NullPointerException e) {
            System.out.println("null list");
        }
        try {
            parameter(null);
        } catch (NullPointerException e) {
            System.out.println("null parameter");
        }
    }
}
