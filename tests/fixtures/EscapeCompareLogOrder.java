// The comparison's use of `value` comes before the inlined return edge in the use list, so the
// walk reaches the comparison before it knows the edge's argument is an alias.
public class EscapeCompareLogOrder {
    private static final class Box {}

    private static Box identity(Box value) {
        return value;
    }

    public static void main(String[] args) {
        var value = new Box();
        System.out.println(value == identity(value));
    }
}
