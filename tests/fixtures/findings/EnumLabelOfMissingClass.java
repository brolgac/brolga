import java.lang.management.MemoryType;

// A qualified enum label whose enum, MemoryType, is not in the library. The label is a finding on
// the method that holds it, as a read of the constant is.
public class EnumLabelOfMissingClass {
    static String name(Object o) {
        return switch (o) {
            case MemoryType.HEAP -> "seconds";
            default -> "other";
        };
    }

    public static void main(String[] args) {
        System.out.println(name("x"));
    }
}
