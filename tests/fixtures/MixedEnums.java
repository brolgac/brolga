import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;

public class MixedEnums {
    enum A { X, Y, Z }
    enum B { P, Q, R }
    enum C { C0, C1, C2, C3, C4, C5, C6, C7, C8, C9,
        C10, C11, C12, C13, C14, C15, C16, C17, C18, C19,
        C20, C21, C22, C23, C24, C25, C26, C27, C28, C29,
        C30, C31, C32 }
    enum Body { FIRST { int value() { return 1; } }, SECOND { int value() { return 2; } };
        abstract int value();
    }

    interface Action { Object run(); }

    static void show(String label, Action action) {
        try {
            System.out.println(label + " " + action.run());
        } catch (Throwable ex) {
            System.out.println(label + " " + ex.getClass().getSimpleName());
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void main(String[] args) {
        show("compare equal", () -> ((Comparable) A.X).compareTo(B.P));
        show("compare unequal", () -> ((Comparable) A.X).compareTo(B.R));
        show("compare reverse", () -> ((Comparable) B.R).compareTo(A.X));
        show("compare body", () -> Body.FIRST.compareTo(Body.SECOND));
        show("compare same", () -> A.X.compareTo(A.Z));
        show("compare null", () -> ((Comparable) A.X).compareTo(null));
        show("compare object", () -> ((Comparable) A.X).compareTo("other"));

        TreeSet<A> typed = new TreeSet<>();
        typed.add(A.X);
        show("typed remove", () -> typed.remove(B.P));
        show("typed remains", () -> typed);
        show("typed contains", () -> typed.contains(B.P));
        TreeMap<A, String> typedMap = new TreeMap<>();
        typedMap.put(A.Y, "yes");
        show("typed map get", () -> typedMap.get(B.Q));
        TreeSet rawSet = new TreeSet();
        rawSet.add(A.X);
        show("raw add", () -> rawSet.add(B.P));
        show("raw contains", () -> rawSet.contains(B.P));
        TreeMap rawMap = new TreeMap();
        rawMap.put(A.X, 1);
        show("raw map put", () -> rawMap.put(B.P, 2));
        show("raw map stays", () -> rawMap);
        show("sort mixed", () -> {
            List mixed = new ArrayList();
            mixed.add(A.X);
            mixed.add(B.P);
            Collections.sort(mixed);
            return mixed;
        });
        show("reverse mixed", () -> ((Comparator) Comparator.reverseOrder()).compare(A.X, B.P));
        show("sorted same", () -> {
            List<A> same = new ArrayList<>();
            same.add(A.Z);
            same.add(A.X);
            Collections.sort(same);
            return same;
        });
        show("body set", () -> EnumSet.of(Body.FIRST, Body.SECOND));
        show("of same 2", () -> EnumSet.of(A.X, A.Z));
        show("of same 3", () -> EnumSet.of(A.X, A.Y, A.Z));
        show("of same 4", () -> EnumSet.of(A.X, A.Y, A.Z, A.X));
        show("of same 5", () -> EnumSet.of(A.X, A.Y, A.Z, A.X, A.Y));
        show("of same varargs", () -> EnumSet.of(A.X, new A[] {A.Y, A.Z}));
        show("of 2 equal", () -> EnumSet.of((Enum) A.X, (Enum) B.P));
        show("of 3 unequal", () -> EnumSet.of((Enum) A.X, (Enum) A.Y, (Enum) B.R));
        show("of 4", () -> EnumSet.of((Enum) A.X, (Enum) A.Y, (Enum) A.Z, (Enum) B.P));
        show("of 5", () -> EnumSet.of((Enum) A.X, (Enum) A.X, (Enum) A.X, (Enum) A.X, (Enum) B.P));
        show("of varargs", () -> EnumSet.of((Enum) A.X, new Enum[] {A.Y, B.P}));
        show("of high", () -> EnumSet.of((Enum) A.X, (Enum) C.C32));
        show("of non-enum", () -> EnumSet.of((Enum) (Object) "other", (Enum) A.X));
        show("of null first", () -> EnumSet.of((Enum) null, (Enum) B.P));
        show("of null second", () -> EnumSet.of((Enum) A.X, (Enum) null));
        show("of foreign then null", () -> EnumSet.of((Enum) A.X, new Enum[] {B.P, null}));
        show("of null then foreign", () -> EnumSet.of((Enum) A.X, new Enum[] {null, B.P}));
        show("of null array", () -> EnumSet.of((Enum) A.X, (Enum[]) null));
        show("range equal", () -> EnumSet.range((Enum) A.X, (Enum) B.P));
        show("range descending mixed", () -> EnumSet.range((Enum) A.Z, (Enum) B.P));
        show("range high", () -> EnumSet.range((Enum) A.X, (Enum) C.C32));
        show("range descending same", () -> EnumSet.range(A.Z, A.X));
        show("range same", () -> EnumSet.range(A.X, A.Z));
        show("range non-enum", () -> EnumSet.range((Enum) A.X, (Enum) (Object) "other"));
        show("range null first", () -> EnumSet.range((Enum) null, (Enum) B.P));
        show("range null second", () -> EnumSet.range((Enum) A.X, (Enum) null));
    }
}
