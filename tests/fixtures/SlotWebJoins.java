import java.util.Iterator;
import java.util.List;

public class SlotWebJoins {
    static final class Once implements Iterator<Integer> {
        private boolean ready = true;
        public boolean hasNext() { return ready; }
        public Integer next() {
            if (!ready) throw new java.util.NoSuchElementException();
            ready = false;
            return 31;
        }
    }

    static int implementations(boolean second) {
        Iterator<Integer> it = List.of(11, 13).iterator();
        if (second) it = new Once();
        int sum = 0;
        while (it.hasNext()) sum += it.next();
        return sum;
    }

    public static void main(String[] args) {
        System.out.println(implementations(false));
        System.out.println(implementations(true));
    }
}
