import java.lang.invoke.MethodHandles;

/** Not planned: classes generated at run time have nothing to run them. */
public class BytecodeGeneration {
    static Class<?> define(MethodHandles.Lookup lookup, byte[] bytes) throws IllegalAccessException {
        return lookup.defineClass(bytes);
    }

    public static void main(String[] args) throws IllegalAccessException {
        System.out.println(define(MethodHandles.lookup(), new byte[0]));
    }
}
