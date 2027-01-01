import java.util.function.Supplier;

class Gone {
    Gone(int x) {}
    static int value;
    int field;
    void m(int arg) {}
    static void call(int arg) {}
}
interface GoneI { default void invoke(int arg) {} }
class GoneT extends RuntimeException {}

class Orphan extends Gone {
    Orphan() { super(0); }
    static { System.out.println("initialized Orphan"); }
    static int sf = 1;
    int f;
    static void s() {}
    void v() {}
}
class Grand extends Orphan { static void s2() {} }
class Impl implements GoneI { static { System.out.println("initialized Impl"); } static void s() {} int f; void v() {} }
interface Sub extends GoneI { void m(); }
class Impl2 implements Sub { public void m() {} static void s() {} }
class OrphanT extends GoneT {}

@interface GoneAnnotation {}
@GoneAnnotation record Pair(Gone component) {}
sealed class Base permits GoneChild {}
final class GoneChild extends Base {}
enum GoneEnum { A, B }
interface Api { Gone f(Gone x); }
class Parent { public Gone f(Gone x) { return x; } }
class Implementation extends Parent implements Api {
    public Gone f(Gone x) { return x; }
}

public class OptionalClasses<T extends Gone> {
    static class Removed {}
    static Gone identity(Gone x) throws GoneT { return x; }
    static int arg() { System.out.println("argument"); return -1; }
    static void fail() {
        Gone.call(arg());
        java.awt.Toolkit.getDefaultToolkit();
    }

    static void repeat() {
        Throwable previous = null;
        for (int i = 0; i < 2; i++) {
            try {
                fail();
            } catch (NoClassDefFoundError e) {
                System.out.println(e + " cause " + e.getCause() + " same " + (e == previous));
                System.out.println(e.getStackTrace()[0]);
                previous = e;
            }
        }
        try {
            fail();
        } catch (LinkageError e) {
            System.out.println(e);
        }
    }

    interface Body { Object run() throws Throwable; }

    static void t(String name, Body b) {
        try {
            System.out.println(name + " -> ok " + b.run());
        } catch (Throwable e) {
            System.out.println(name + " -> " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    static Object nul() { return null; }

    public static void main(String[] args) {
        Object o = new Object();
        repeat();
        t("constructor order", () -> new Gone(arg()));
        t("negative array", () -> new Gone[arg()]);
        t("static store", () -> Gone.value = arg());
        t("field store", () -> ((Gone) null).field = arg());
        t("call", () -> { ((Gone) null).m(arg()); return 1; });
        t("interface", () -> { ((GoneI) null).invoke(arg()); return 1; });
        t("annotation and record", () -> new Pair(null).component());
        t("permits", () -> new Base().getClass());
        t("nest", () -> new OptionalClasses<>().getClass());
        t("signature", () -> identity(null));
        t("implementation", () -> { Api api = new Implementation(); return api.f(null); });
        t("override", () -> { Parent p = new Implementation(); return p.f(null); });
        t("enum", () -> { GoneEnum g = null; return switch (g) {
            case null -> 0; case A -> 1; default -> 2;
        }; });
        t("catch literal", () -> Catch.class);
        t("direct catch", () -> Direct.unrelated());
        t("direct cast", () -> (Gone) nul());
        t("direct test", () -> o instanceof Gone);
        t("direct literal", () -> Gone[][].class);
        t("instanceof null", () -> nul() instanceof Orphan);
        t("instanceof null again", () -> nul() instanceof Orphan);
        t("instanceof obj", () -> o instanceof Orphan);
        t("instanceof obj again", () -> o instanceof Orphan);
        t("instanceof grand", () -> o instanceof Grand);
        t("instanceof impl", () -> o instanceof Impl);
        t("instanceof impl2", () -> o instanceof Impl2);
        t("instanceof sub-iface", () -> o instanceof Sub);
        t("checkcast null", () -> (Orphan) nul());
        t("checkcast obj", () -> (Orphan) o);
        t("instanceof array null", () -> nul() instanceof Orphan[]);
        t("instanceof array obj", () -> o instanceof Orphan[]);
        t("instanceof array array", () -> (Object) new Object[0] instanceof Orphan[]);
        t("checkcast array null", () -> (Orphan[]) nul());
        t("checkcast array obj", () -> (Orphan[]) o);
        t("new", () -> new Orphan());
        t("new impl", () -> new Impl());
        t("anewarray", () -> new Orphan[1].length);
        t("anewarray impl", () -> new Impl[1].length);
        t("anewarray sub-iface", () -> new Sub[1].length);
        t("anewarray zero", () -> new Orphan[0].length);
        t("multianewarray", () -> new Orphan[1][1].length);
        t("multianewarray partial", () -> new Orphan[1][].length);
        t("ldc", () -> Orphan.class);
        t("ldc array", () -> Orphan[].class);
        t("invokestatic", () -> { Orphan.s(); return 1; });
        t("invokestatic grand", () -> { Grand.s2(); return 1; });
        t("invokestatic impl", () -> { Impl.s(); return 1; });
        t("invokestatic impl2", () -> { Impl2.s(); return 1; });
        t("getstatic", () -> Orphan.sf);
        t("putstatic", () -> Orphan.sf = 2);
        t("getfield null", () -> ((Orphan) nul()).f);
        t("putfield null", () -> ((Orphan) nul()).f = 3);
        t("invokevirtual null", () -> { ((Orphan) nul()).v(); return 1; });
        t("invokeinterface null", () -> { ((Sub) nul()).m(); return 1; });
        t("catch not thrown", () -> Catch.notThrown());
        t("catch other thrown", () -> Catch.otherThrown());
        t("method holding a catch, no throw", () -> Catch2.unrelated());
        t("lambda type", () -> { Supplier<Orphan> s = () -> null; return s.get(); });
        t("ctor ref", () -> { Supplier<Object> s = Orphan::new; return "linked"; });
        t("static ref", () -> { Runnable r = Orphan::s; return "linked"; });
        t("switch", () -> switch (o) { case Orphan x -> 1; default -> 2; });
        t("switch null", () -> switch (nul()) { case null -> 0; case Orphan x -> 1; default -> 2; });
    }
}

class Catch {
    static Object notThrown() {
        try { return "body"; } catch (OrphanT e) { return "caught"; }
    }
    static Object otherThrown() {
        try { throw new IllegalStateException("boom"); }
        catch (OrphanT e) { return "caught"; }
        catch (IllegalStateException e) { return "later handler"; }
    }
}
class Catch2 {
    static Object unrelated() { return "ran"; }
    static Object other() {
        try { return "body"; } catch (OrphanT e) { return "caught"; }
    }
}


class Direct {
    static Object unrelated() { return "ran"; }
    static void unused() {
        try { System.out.println("unreached"); } catch (GoneT e) {}
    }
}
