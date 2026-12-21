import java.lang.invoke.MethodHandles;

/** Missing: {@code java.lang.invoke} method handles and {@code VarHandle}. */
public class MethodHandlesUse {
    public static void main(String[] args) {
        System.out.println(MethodHandles.lookup().lookupClass());
    }
}
