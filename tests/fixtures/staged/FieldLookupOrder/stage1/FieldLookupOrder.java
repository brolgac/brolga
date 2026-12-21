// Stage 1: `FieldSub.X` resolves to `FieldBase.X`, so javac emits `getstatic FieldSub.X`.
// Stage 2 recompiles the interfaces alone so they declare the same fields. Field resolution
// (JVMS §5.4.3.2) searches direct superinterfaces, recursively, before the superclass, so the
// unchanged class files must now read the interface fields.

interface FieldIface {}

class FieldBase {
    static int X = 2;
    static int W = 20;
    static String Y = String.valueOf(21);
}

class FieldSub extends FieldBase implements FieldIface {}

public class FieldLookupOrder {
    public static void main(String[] args) {
        System.out.println(FieldSub.X);
        System.out.println(FieldSub.W);
        System.out.println(FieldSub.Y);
        System.out.println(FieldBase.X);
    }
}
