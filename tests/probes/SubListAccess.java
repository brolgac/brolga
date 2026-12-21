import java.util.*;

/** How indexOfSubList and lastIndexOfSubList reach a source without random access, by its size. */
public class SubListAccess {
    static final class Seq extends AbstractList<Integer> {
        final int n;
        final Set<String> used = new TreeSet<>();
        Seq(int n) { this.n = n; }
        @Override public int size() { return n; }
        @Override public Integer get(int i) { used.add("get"); return i; }
        @Override public Iterator<Integer> iterator() { used.add("iterator"); return super.iterator(); }
        @Override public ListIterator<Integer> listIterator() { used.add("listIterator()"); return super.listIterator(); }
        @Override public ListIterator<Integer> listIterator(int i) { used.add("listIterator(i)"); return super.listIterator(i); }
    }

    public static void main(String[] args) {
        String prevFirst = null, prevLast = null;
        for (int n = 1; n <= 400; n++) {
            Seq a = new Seq(n);
            Collections.indexOfSubList(a, List.of(-1, -2));
            Seq b = new Seq(n);
            Collections.lastIndexOfSubList(b, List.of(-1, -2));
            String first = a.used.toString(), last = b.used.toString();
            if (!first.equals(prevFirst) || !last.equals(prevLast)) {
                System.out.println("size " + n + ": indexOf " + first + ", lastIndexOf " + last);
                prevFirst = first;
                prevLast = last;
            }
        }
        Seq m = new Seq(40);
        System.out.println("match at 30: " + Collections.indexOfSubList(m, List.of(30, 31)) + " " + m.used);
    }
}
