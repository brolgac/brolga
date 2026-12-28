import java.io.Serializable;
import java.util.*;

public class InterfaceMembership {
    interface A { int value(); }
    interface B extends A { }
    interface Empty { }
    interface Absent { }
    static class Parent implements B, Empty { public int value() { return 17; } }
    static class Child extends Parent { }
    record Item(int value) implements A { }
    enum Choice implements A { ONE; public int value() { return 31; } }
    static int a(Object x) { try { A v = (A) x; return v == null ? 0 : v.value(); } catch (ClassCastException e) { return -1; } }
    static int serial(Object x) { try { Serializable s = (Serializable) x; return s == null ? 0 : 1; } catch (ClassCastException e) { return -1; } }
    static int cloneable(Object x) { try { Cloneable c = (Cloneable) x; return c == null ? 0 : 1; } catch (ClassCastException e) { return -1; } }
    static int absent(Object x) { try { Absent a = (Absent) x; return a == null ? 0 : 1; } catch (ClassCastException e) { return -1; } }
    public static void main(String[] args) {
        A lambda = () -> 43;
        A reference = Choice.ONE::value;
        Object[] values = { null, new Object(), new Parent(), new Child(), new Item(23), Choice.ONE,
            lambda, reference, "text", 42, String.class, int.class, String[].class,
            new Exception(), new ClassCastException(), new OutOfMemoryError(),
            new boolean[0], new byte[0], new char[0], new short[0], new int[0], new long[0],
            new float[0], new double[0], new Object[0], new String[0], new A[0], new int[1][1],
            new ArrayList<>(), new HashMap<>(), List.of(1).iterator() };
        for (Object x : values) {
            System.out.println(a(x) + ":" + serial(x) + ":" + cloneable(x) + ":" + absent(x));
            System.out.println((x instanceof A) + ":" + (x instanceof B) + ":" + (x instanceof Empty)
                + ":" + (x instanceof Absent) + ":" + (x instanceof Serializable) + ":" + (x instanceof Cloneable)
                + ":" + (x instanceof List) + ":" + (x instanceof Iterator)
                + ":" + (x instanceof java.lang.reflect.Type) + ":" + (x instanceof java.lang.reflect.GenericDeclaration)
                + ":" + (x instanceof java.lang.reflect.AnnotatedElement));
        }
        // Check handler selection and finally on both the successful and failing paths.
        for (Object x : values) {
            try { System.out.println(((A) x) == null); }
            catch (ClassCastException e) { System.out.println("caught"); }
            finally { System.out.println("finally"); }
        }
    }
}
