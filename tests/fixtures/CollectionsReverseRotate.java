import java.util.*;

/** The get and set calls Collections.reverse and Collections.rotate make on sequential and random-access lists. */
public class CollectionsReverseRotate {
    static final class Recording extends AbstractList<Integer> {
        final int[] data;
        final StringBuilder log = new StringBuilder();
        int calls;
        Recording(int size) {
            data = new int[size];
            for (int i = 0; i < size; i++) data[i] = i;
        }
        public int size() { return data.length; }
        public Integer get(int i) { calls++; if (log.length() < 300) log.append('g').append(i).append(' '); return data[i]; }
        public Integer set(int i, Integer v) { calls++; if (log.length() < 300) log.append('s').append(i).append(' '); int old = data[i]; data[i] = v; return old; }
    }

    static final class RandomRecording extends AbstractList<Integer> implements RandomAccess {
        final Recording inner;
        RandomRecording(int size) { inner = new Recording(size); }
        public int size() { return inner.size(); }
        public Integer get(int i) { return inner.get(i); }
        public Integer set(int i, Integer v) { return inner.set(i, v); }
    }


    public static void main(String[] args) {
        for (int size = 0; size <= 40; size++) {
            Recording seq = new Recording(size);
            Collections.reverse(seq);
            RandomRecording ra = new RandomRecording(size);
            Collections.reverse(ra);
            System.out.println("seq " + size + ": " + seq.log + "| " + Arrays.toString(seq.data).length());
            System.out.println("ra  " + size + ": " + ra.inner.log);
        }
        for (int size : new int[] {1, 2, 5, 10, 50, 99, 100, 101, 150, 1000}) {
            for (int distance : new int[] {1, -1, 3, size / 2, size + 2}) {
                Recording seq = new Recording(size);
                Collections.rotate(seq, distance);
                RandomRecording ra = new RandomRecording(size);
                Collections.rotate(ra, distance);
                System.out.println("seq " + size + " by " + distance + ": calls " + seq.calls + " " + seq.log);
                System.out.println("ra  " + size + " by " + distance + ": calls " + ra.inner.calls + " " + ra.inner.log
                        + " equal " + Arrays.equals(seq.data, ra.inner.data));
            }
        }
    }
}
