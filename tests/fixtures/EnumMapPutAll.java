import java.util.EnumMap;

public class EnumMapPutAll {
    enum A { X, Y, Z }
    enum B { P, Q }

    interface Action { Object run(); }

    static void show(String label, Action action) {
        try {
            System.out.println(label + " " + action.run());
        } catch (RuntimeException e) {
            System.out.println(label + " " + e.getClass().getSimpleName());
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void main(String[] args) {
        EnumMap<A, Integer> target = new EnumMap<>(A.class);
        target.put(A.X, 1);
        EnumMap<B, Integer> foreign = new EnumMap<>(B.class);
        show("empty foreign", () -> {
            ((EnumMap) target).putAll(foreign);
            return target;
        });
        foreign.put(B.P, 2);
        show("nonempty foreign", () -> {
            ((EnumMap) target).putAll(foreign);
            return target;
        });
        show("remaining", () -> target);
    }
}
