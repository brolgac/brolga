import java.util.*;

/** Collections.binarySearch on lists too large to store, and how it reaches the elements of a sequential list. */
public class CollectionsBinarySearch {
    /** Element i is 2i, so odd keys are absent; nothing is stored. */
    static final class Evens extends AbstractList<Integer> implements RandomAccess {
        final int size;
        Evens(int size) { this.size = size; }
        public int size() { return size; }
        public Integer get(int i) {
            Objects.checkIndex(i, size);
            return i * 2;
        }
    }

    /** A sequential list that counts how it is read. */
    static final class Counting extends AbstractSequentialList<Integer> {
        final int size;
        long gets, iterators, steps;
        Counting(int size) { this.size = size; }
        public int size() { return size; }
        public Integer get(int i) { gets++; return super.get(i); }
        public ListIterator<Integer> listIterator(int start) {
            iterators++;
            List<Integer> backing = new Evens(size);
            ListIterator<Integer> it = backing.listIterator(start);
            return new ListIterator<>() {
                public boolean hasNext() { return it.hasNext(); }
                public Integer next() { steps++; return it.next(); }
                public boolean hasPrevious() { return it.hasPrevious(); }
                public Integer previous() { steps++; return it.previous(); }
                public int nextIndex() { return it.nextIndex(); }
                public int previousIndex() { return it.previousIndex(); }
                public void remove() { throw new UnsupportedOperationException(); }
                public void set(Integer e) { throw new UnsupportedOperationException(); }
                public void add(Integer e) { throw new UnsupportedOperationException(); }
            };
        }
    }

    public static void main(String[] args) {
        int big = Integer.MAX_VALUE / 2 + 1000;
        Evens huge = new Evens(big);
        for (long key : new long[] {0, 1, 2L * (big - 1), 2L * (big - 1) - 1, 2L * big, Integer.MAX_VALUE - 1, -5, big, big + 1L}) {
            if (key == (int) key) {
                System.out.println("huge " + key + " -> " + Collections.binarySearch(huge, (int) key));
                System.out.println("huge cmp " + key + " -> " + Collections.binarySearch(huge, (int) key, Comparator.naturalOrder()));
            }
        }
        for (int size : new int[] {0, 1, 2, 10, 100, 1000, 4999, 5000, 5001}) {
            for (int key : new int[] {-1, 0, size, 2 * size - 2, 2 * size + 1}) {
                Counting list = new Counting(size);
                int r = Collections.binarySearch(list, key);
                System.out.println("seq size " + size + " key " + key + " -> " + r + " gets " + list.gets
                        + " iterators " + list.iterators + " steps " + list.steps);
            }
        }
    }
}
