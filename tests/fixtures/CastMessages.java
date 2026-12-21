import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/**
 * Messages of the {@code ClassCastException} a failed cast throws: class, interface and array
 * targets, with each side in java.base, java.logging or the application.
 */
public class CastMessages {
    interface Shape {}

    static class Box {}

    static void show(String label, Runnable r) {
        try {
            r.run();
            System.out.println(label + ": none");
        } catch (ClassCastException e) {
            System.out.println(label + ": " + e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) {
        Object text = "text", five = 5, box = new Box(), ints = new int[1], strings = new String[1];
        Object list = new ArrayList<String>(), level = Level.INFO, anon = new Object() {};
        Object mode = java.math.RoundingMode.UP;
        show("String to Integer", () -> { Integer x = (Integer) text; });
        show("Integer to String", () -> { String x = (String) five; });
        show("Box to Shape", () -> { Shape x = (Shape) box; });
        show("Box to Runnable", () -> { Runnable x = (Runnable) box; });
        show("ArrayList to Map", () -> { Map<?, ?> x = (Map<?, ?>) list; });
        show("int[] to Object[]", () -> { Object[] x = (Object[]) ints; });
        show("String[] to Integer[]", () -> { Integer[] x = (Integer[]) strings; });
        show("int[] to String", () -> { String x = (String) ints; });
        show("Box to int[]", () -> { int[] x = (int[]) box; });
        show("Box[][] to Shape[]", () -> { Shape[] x = (Shape[]) (Object) new Box[1][1]; });
        show("Box[] to Object[][]", () -> { Object[][] x = (Object[][]) (Object) new Box[0]; });
        show("long[][] to int[][]", () -> { int[][] x = (int[][]) (Object) new long[0][0]; });
        show("Integer to Comparable[]", () -> { Comparable<?>[] x = (Comparable<?>[]) five; });
        show("Level to String", () -> { String x = (String) level; });
        show("Box to Level", () -> { Level x = (Level) box; });
        show("Level[] to String[]", () -> { String[] x = (String[]) (Object) new Level[0]; });
        show("anonymous to Box", () -> { Box x = (Box) anon; });
        show("enum to Box", () -> { Box x = (Box) mode; });
        show("erased generic", () -> {
            List<Integer> l = (List<Integer>) (List<?>) new ArrayList<>(List.of("x"));
            int v = l.get(0);
        });
        show("Class.cast", () -> String.class.cast(five));
        show("null to Box", () -> { Box x = (Box) (Object) null; });
    }
}
