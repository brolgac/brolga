// A constructor reference initializes its class before it converts its arguments, as the `new`
// at the head of the JVM's generated method does (JLS 12.4.1, 15.13.3). A null that fails to
// unbox and a value that fails a cast therefore both run the initializer first, and an
// initializer that fails decides what the call throws. A static method reference converts its
// arguments first, because its class is initialized by the call after them.
public class ClassInitCtorRefs {
    interface Make { Object make(Integer i); }

    interface RawMake<T> { Object make(T i); }

    interface Call { int call(Integer i); }

    static class Counted {
        static { System.out.println("  init Counted"); }
        Counted(int i) { System.out.println("  Counted(" + i + ")"); }
    }

    static class Failing {
        static int n = fail();
        static int fail() {
            System.out.println("  init Failing");
            throw new IllegalStateException("bad");
        }
        Failing(int i) {}
    }

    static class Cast {
        static { System.out.println("  init Cast"); }
        Cast(String s) { System.out.println("  Cast(" + s + ")"); }
    }

    static class Statics {
        static { System.out.println("  init Statics"); }
        static int twice(int i) { return 2 * i; }
    }

    static void attempt(String label, Runnable r) {
        System.out.println(label);
        try {
            r.run();
        } catch (Throwable t) {
            System.out.println("  threw " + t.getClass().getName());
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void main(String[] args) {
        Make counted = Counted::new;
        System.out.println("created");
        attempt("null argument", () -> counted.make(null));
        attempt("value argument", () -> counted.make(7));

        Make failing = Failing::new;
        for (int i = 0; i < 2; i++) {
            attempt("failing target " + i, () -> failing.make(null));
        }

        RawMake<String> typed = Cast::new;
        RawMake raw = typed;
        attempt("cast argument", () -> raw.make(new Object()));
        attempt("good argument", () -> typed.make("ok"));

        Call twice = Statics::twice;
        attempt("static null", () -> twice.call(null));
        attempt("static value", () -> System.out.println("  " + twice.call(4)));
    }
}
