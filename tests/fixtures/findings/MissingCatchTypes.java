import java.util.function.*;

class GoneA extends RuntimeException {}
class GoneB extends RuntimeException {}
interface GoneI {}

class Parent {
    static int value = MissingCatchTypes.mark("parent");
    static int ok() { return value; }
    Parent() { System.out.println("parent ctor"); }
    int instance() { return value; }
}
class Child extends Parent implements Fields {
    static int own = MissingCatchTypes.mark("child");
    static int call() { return own; }
    Child(int i) {}
    void bad() { try { call(); } catch (GoneA e) {} }
}
class Unloaded extends Parent implements GoneI {}
class Healthy extends Parent {
    Healthy(int i) { super(); System.out.println(super.instance()); }
    static int x = MissingCatchTypes.mark("healthy");
}
interface Fields {
    int FIELD = MissingCatchTypes.mark("fields");
    static int read() { return FIELD; }
}
interface Derived extends Fields {
    int OWN = MissingCatchTypes.mark("derived");
    static void bad() { try { Fields.read(); } catch (GoneA e) {} }
}
interface Plain {
    int X = MissingCatchTypes.mark("plain");
    static void bad() { try { Fields.read(); } catch (GoneA e) {} }
}
class Ordinary implements Plain {}
interface Action extends Plain { void run(); }

// Verification succeeds here. Only the default interfaces initialize, in order,
// until an instruction in an initializer actually needs the missing dependency.
interface Quiet {
    int Q = MissingCatchTypes.mark("quiet");
}
interface Failing extends First {
    int F = fail();
    default void f() {}
    static int fail() {
        MissingCatchTypes.mark("failing");
        return GoneA.class.getName().length();
    }
}
class Partial extends Base implements Quiet, Failing, Last {
    static int P = MissingCatchTypes.mark("partial");
}

class Base { static int x = MissingCatchTypes.mark("base"); }
interface First {
    int Y = MissingCatchTypes.mark("first");
    default void first() {}
}
interface Broken extends First {
    int Z = MissingCatchTypes.mark("broken");
    default void broken() {}
    static int call() { return Z; }
    static void bad() { try { call(); } catch (GoneB e) {} }
}
interface Middle extends Broken {
    int M = MissingCatchTypes.mark("middle");
    static int read() { return M; }
}
interface Last {
    int V = MissingCatchTypes.mark("last");
    default void last() {}
}
class Implement extends Base implements Middle, Last {
    static int value = MissingCatchTypes.mark("implement");
    static int call() { return value; }
}
class Subclass extends Implement {}
public class MissingCatchTypes {
    static int mark(String s) { System.out.println(s); return 7; }
    static void test(String label, Supplier<Object> op) {
        try { System.out.println(label + " " + op.get()); }
        catch (Throwable e) { System.out.println(label + " " + e); }
    }
    public static void main(String[] args) {
        Object o = new Object();
        test("literal", () -> Child.class);
        test("array", () -> new Child[1].length);
        test("test", () -> o instanceof Child);
        test("cast", () -> (Child)o);
        test("virtual", () -> ((Child)null).instance());
        test("load", () -> Unloaded.ok());
        test("load field", () -> Unloaded.value);
        test("load store", () -> Unloaded.value = mark("load rhs"));
        test("static", () -> Child.ok());
        test("read", () -> Child.value);
        test("write", () -> Child.value = mark("rhs"));
        test("inherited ref", () -> { IntSupplier f = Child::ok; return f.getAsInt(); });
        test("interface field", () -> Child.FIELD);
        test("derived field", () -> Derived.FIELD);
        test("interface method", () -> Fields.read());
        test("derived own", () -> Derived.OWN);
        test("constructor", () -> new Healthy(mark("arg")).getClass());
        test("static ref", () -> { IntSupplier f = Child::call; mark("static linked"); return f.getAsInt(); });
        test("ctor ref", () -> { IntFunction<Child> f = Child::new; mark("ctor linked"); return f.apply(0); });
        test("instance ref", () -> { Consumer<Child> f = Child::bad; return "linked"; });
        test("signature", () -> { Supplier<Child> f = () -> null; return f.get(); });
        test("own method", () -> Child.call());
        test("own field", () -> Child.own);
        test("own store", () -> Child.own = mark("rhs2"));
        test("new", () -> new Child(mark("arg2")));
        test("closure", () -> { Action action = () -> {}; return "linked"; });
        test("ordinary", () -> new Ordinary().getClass());
        test("middle", () -> Middle.read());
        test("default", () -> new Implement().getClass());
        test("repeat", () -> Implement.call());
        test("sub", () -> Subclass.value);
        test("direct", () -> Broken.call());
        test("partial", () -> new Partial().getClass());
    }
}
