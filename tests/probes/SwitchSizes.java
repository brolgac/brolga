import java.util.*;

/**
 * Sweeps list sizes and prints every size where the calls Collections.binarySearch, rotate or
 * reverse make on a sequential list change kind. Kind is index access (get/set, no list
 * iterator) or iterator access (at least one listIterator call).
 */
public class SwitchSizes {
    static final class Sequential extends AbstractSequentialList<Integer> {
        final int[] data;
        long gets, sets, iterators;
        Sequential(int size) { data = new int[size]; for (int i = 0; i < size; i++) data[i] = 2 * i; }
        public int size() { return data.length; }
        public Integer get(int i) { gets++; return data[i]; }
        public Integer set(int i, Integer v) { sets++; int old = data[i]; data[i] = v; return old; }
        public ListIterator<Integer> listIterator(int start) {
            iterators++;
            return new ListIterator<>() {
                int cursor = start, last = -1;
                public boolean hasNext() { return cursor < data.length; }
                public Integer next() { last = cursor; return data[cursor++]; }
                public boolean hasPrevious() { return cursor > 0; }
                public Integer previous() { last = --cursor; return data[cursor]; }
                public int nextIndex() { return cursor; }
                public int previousIndex() { return cursor - 1; }
                public void set(Integer v) { data[last] = v; }
                public void remove() { throw new UnsupportedOperationException(); }
                public void add(Integer v) { throw new UnsupportedOperationException(); }
            };
        }
        String kind() { return iterators == 0 ? "index" : "iterator"; }
    }

    interface Op { void run(Sequential list); }

    static void sweep(String name, int max, Op op) {
        String previous = null;
        for (int size = 2; size <= max; size++) {
            Sequential list = new Sequential(size);
            op.run(list);
            String kind = list.kind();
            if (!kind.equals(previous)) {
                System.out.println(name + " size " + size + ": " + kind + " (gets " + list.gets + ", sets " + list.sets + ", listIterator " + list.iterators + ")");
                previous = kind;
            }
        }
        System.out.println(name + " swept 2.." + max);
    }

    public static void main(String[] args) {
        sweep("binarySearch", 200_000, l -> Collections.binarySearch(l, 1));
        sweep("rotate", 20_000, l -> Collections.rotate(l, 1));
        sweep("reverse", 20_000, Collections::reverse);
    }
}
