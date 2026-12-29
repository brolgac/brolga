import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedList;
import java.util.List;
import java.util.function.IntUnaryOperator;

/** A call reads its method without a test where the receiver was already asked for the interface. */
public class ProvenInterfaceCalls {
    interface Shape {
        int area();
        int edges();
        default int twice() { return 2 * area(); }
    }
    interface Solid extends Shape {
        int volume();
    }
    /** No class implements it. */
    interface Nowhere {
        int at();
    }
    record Square(int side) implements Shape {
        public int area() { return side * side; }
        public int edges() { return 4; }
    }
    record Cube(int side) implements Comparable<Cube>, Solid {
        public int area() { return 6 * side * side; }
        public int edges() { return 12; }
        public int volume() { return side * side * side; }
        public int compareTo(Cube other) { return Integer.compare(side, other.side); }
        @Override public int twice() { return -1; }
    }

    static int afterCast(Object o) {
        var shape = (Shape) o;
        return shape.area() * 100 + shape.edges() * 10 + shape.twice();
    }
    static int afterTest(Object o) {
        return o instanceof Shape shape ? shape.edges() + shape.area() : -7;
    }
    /** The second call names an interface above the one of the cast. */
    static int above(Object o) {
        var solid = (Solid) o;
        return solid.volume() + ((Shape) solid).area();
    }
    static int nowhere(Object o) {
        return ((Nowhere) o).at();
    }
    /** Only one path asks. */
    static int onePath(Object o, boolean ask) {
        Object same = ask ? (Shape) o : o;
        return ((Shape) same).edges();
    }
    static int nested(List<List<Integer>> rows) {
        int sum = 0;
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            for (int k = 0; k < row.size(); k++) sum = sum * 3 + row.get(k);
        }
        return sum;
    }
    static int queue(Object o) {
        var deque = (Deque<?>) o;
        int sum = deque.size();
        for (Object x : (Collection<?>) deque) sum = sum * 5 + (Integer) x;
        return sum;
    }
    static void print(String name, java.util.concurrent.Callable<Integer> call) {
        try {
            System.out.println(name + " " + call.call());
        } catch (Exception e) {
            System.out.println(name + " " + e.getClass().getName());
        }
    }

    public static void main(String[] args) {
        Object[] values = {new Square(3), new Cube(2), null, "text", new int[1], (IntUnaryOperator) x -> x};
        for (Object value : values) {
            print("cast", () -> afterCast(value));
            print("test", () -> afterTest(value));
            print("above", () -> above(value));
            print("nowhere", () -> nowhere(value));
            print("one path", () -> onePath(value, true));
            print("other path", () -> onePath(value, false));
        }
        List<List<Integer>> rows = new ArrayList<>();
        rows.add(new ArrayList<>(List.of(1, 2, 3)));
        rows.add(new LinkedList<>(List.of(4, 5)));
        rows.add(List.of(6));
        print("nested", () -> nested(rows));
        rows.add(null);
        print("nested with null", () -> nested(rows));
        for (Object queue : new Object[] {new ArrayDeque<>(List.of(1, 2)), new LinkedList<>(List.of(3)), rows, null}) {
            print("queue", () -> queue(queue));
        }
    }
}
