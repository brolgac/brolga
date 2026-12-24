import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Arrays;
import java.util.Comparator;

/** Constant names of JDK methods: one the library lacks, and an overload it has beside one it lacks. */
public class LookupBesideMissingOverload {
    public static void main(String[] args) throws Throwable {
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        try {
            lookup.findStatic(System.class, "runFinalization", MethodType.methodType(void.class));
        } catch (Error e) {
            System.out.println(e.getMessage());
        }
        MethodHandle equal = lookup.findStatic(Arrays.class, "equals",
                MethodType.methodType(boolean.class, int[].class, int[].class));
        System.out.println((boolean) equal.invokeExact(new int[] {1}, new int[] {1}));
        try {
            lookup.findStatic(Arrays.class, "equals",
                    MethodType.methodType(boolean.class, Object[].class, Object[].class, Comparator.class));
        } catch (Error e) {
            System.out.println(e.getMessage());
        }
    }
}
