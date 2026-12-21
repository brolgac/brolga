// Trap builds add a parameter check at the inlined `bump` call, which leaves the comparison's use
// ahead of the inlined return edge. Trust builds put the edge first.
public class EscapeCompareTrapOrder {
    private static final class Box {
        int number;

        Box() {
            number = 7;
        }
    }

    private static Box identity(Box value) {
        return value;
    }

    private static int bump(Box value) {
        return ++value.number;
    }

    public static void main(String[] args) {
        var value = new Box();
        boolean same = value == identity(value);
        int number = bump(value);
        System.out.println(same);
        System.out.println(number);
    }
}
