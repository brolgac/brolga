import java.util.EnumSet;

public class RawEnumSet {
    enum First { A, B }
    enum Second { C, D }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void main(String[] args) {
        Enum a = First.A;
        Enum d = Second.D;
        try {
            EnumSet.of(a, d);
            System.out.println("of accepted");
        } catch (ClassCastException e) {
            System.out.println("of rejected");
        }
        try {
            EnumSet.range(a, d);
            System.out.println("range accepted");
        } catch (ClassCastException e) {
            System.out.println("range rejected");
        }
    }
}
