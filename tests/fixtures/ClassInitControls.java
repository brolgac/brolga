// Class initialization cases from the conformance review: triggers, constants, array creation and
// inherited statics; superinterfaces with default methods, bridges and private methods; cycles;
// failed initializers and retries; exception handlers around a trigger; barriers; escaped receivers;
// method references; nested and inner classes; and enum switches. Each case is a class of its own
// whose `main` the driver calls in turn.
public class ClassInitControls {
    public static void main(String[] args) {
        System.out.println("== First");
        First.main(args);
        System.out.println("== Interfaces");
        Interfaces.main(args);
        System.out.println("== Priv");
        Priv.main(args);
        System.out.println("== Bridges");
        Bridges.main(args);
        System.out.println("== Cycles");
        Cycles.main(args);
        System.out.println("== Failed");
        Failed.main(args);
        System.out.println("== Edges");
        Edges.main(args);
        System.out.println("== CheckLater");
        CheckLater.main(args);
        System.out.println("== CallBarrier");
        CallBarrier.main(args);
        System.out.println("== Leak");
        Leak.main(args);
        System.out.println("== Refs");
        Refs.main(args);
        System.out.println("== StaticRef");
        StaticRef.main(args);
        System.out.println("== FailHost");
        FailHost.main(args);
        System.out.println("== Nested");
        Nested.main(args);
        System.out.println("== Switches");
        Switches.main(args);
        System.out.println("== Mapping");
        Mapping.main(args);
        System.out.println("== MapFail");
        MapFail.main(args);
        System.out.println("== EnumTable");
        EnumTable.main(args);
    }
}

class First {
    static int mark(String s) { System.out.println(s); return 7; }
    static class A {
        static final int K = 4;
        static final String S = "string";
        static int x = mark("A");
        A(int n) { mark("ctor"); }
    }
    static class B { static int x = mark("B"); static void call(int i) { mark("call"); } }
    static class C { static int x = mark("C"); }
    static class D { static int x = mark("D"); }
    static class E extends D { static int y = mark("E"); }
    static class F extends B { static int y = mark("F"); }
    public static void main(String[] args) {
        System.out.println(A.K + A.S);
        System.out.println(new A[2][1].length);
        System.out.println(A.class.getName());
        new A(mark("argument"));
        F.call(mark("parameter"));
        C.x = mark("rhs") + 1;
        System.out.println(C.x);
        System.out.println(E.x);
        System.out.println(E.y);
    }
}

class Interfaces {
    static int m(String s) { System.out.println(s); return 1; }
    interface Root { int r = m("root"); default void f() {} }
    interface Left extends Root { int l = m("left"); default void g() {} }
    interface Raw extends Root { int t = m("raw"); }
    interface Right extends Raw { int y = m("right"); default void h() {} }
    interface Field extends Root { int x = m("field"); }
    interface Sub extends Field { int q = m("sub"); }
    static class Base { static int a = m("base"); }
    static class C extends Base implements Left, Right, Sub { static int z = m("C"); }
    public static void main(String[] args) {
        System.out.println(Sub.x);
        new C();
        System.out.println(C.t);
    }
}

class Priv {
    static int mark(int n) { System.out.println(n); return n; }
    interface I { int x=mark(1); private void m(){} }
    static class A implements I { static int y=mark(2); }
    public static void main(String[] args){ new A(); }
}

class Bridges {
    static int m(String s) { System.out.println(s); return 1; }
    interface Generic<T> { int x = m("generic"); T get(); }
    interface Child extends Generic<String> { int y = m("child"); String get(); }
    static class C implements Child { static { m("class"); } public String get() { return "x"; } }
    public static void main(String[] args) { new C(); }
}

class Cycles {
    static int m(String s, int n) { System.out.println(s + n); return n + 1; }
    static class A { static int x = m("a sees ", B.y); }
    static class B { static int y = m("b sees ", A.x); }
    static class Parent { static int p = m("parent sees ", Child.c); }
    interface I { int i = m("I sees ", Child.c); default void f() {} }
    static class Child extends Parent implements I { static int c = m("child sees ", p + i); }
    static class Own {
        static int before = read();
        static int n = 9;
        static int read() { return n; }
    }
    static class S { static int s = m("S sees ", T.t); }
    static class T extends S { static int t = m("T sees ", S.s); }
    public static void main(String[] args) {
        System.out.println(A.x);
        System.out.println(Child.c);
        System.out.println(Own.before + "/" + Own.n);
        System.out.println(S.s);
    }
}

class Failed {
    static int fail(String s) { System.out.println(s); throw new IllegalStateException(s); }
    static class Super { static int x = fail("super"); }
    static class Child extends Super { static int y = fail("child"); }
    interface Bad { int x = fail("interface"); default void f() {} }
    static class Impl implements Bad {}
    static class Direct { static int x = fail("direct"); }
    static class Wrong { static int x = error(); static int error() { throw new AssertionError("E"); } }
    static void show(Throwable e) {
        while (e != null) {
            System.out.println(e.getClass().getName() + " | " + e.getMessage());
            e = e.getCause();
        }
    }
    public static void main(String[] args) {
        for (int i = 0; i < 3; i++) {
            try { System.out.println(Direct.x); } catch (Throwable e) { show(e); }
        }
        for (int i = 0; i < 2; i++) {
            try { System.out.println(Child.y); } catch (Throwable e) { show(e); }
            try { new Impl(); } catch (Throwable e) { show(e); }
            try { new Wrong(); } catch (Throwable e) { show(e); }
        }
        try { System.out.println(Super.x); } catch (Throwable e) { show(e); }
        try { System.out.println(Bad.x); } catch (Throwable e) { show(e); }
        System.out.println(new Direct[1].length);
    }
}

class Edges {
    static class Fail {
        static int n = init();
        static int init() { System.out.println("start"); throw new IllegalArgumentException(); }
    }
    static class Late { static int n = init(); static int init() { System.out.println("late"); return 3; } }
    static void read(int count) {
        for (int i = 0; i < count; i++) {
            try { System.out.println(Fail.n); } catch (Error e) { System.out.println(e.getClass().getName()); }
            try { System.out.println(Fail.n); } catch (Error e) { System.out.println(e.getClass().getName()); }
            if (i == 0) continue;
            if (i == 2) System.out.println(Late.n);
            System.out.println(Late.n + Late.n);
        }
    }
    public static void main(String[] args) { read(3); }
}

class CheckLater {
    static class Lazy { static int x = init(); static int init() { System.out.println("init"); return 8; } }
    static void touch() { System.out.println("call"); System.out.println(Lazy.x); }
    static void loop(int n) {
        int sum = 0;
        for (int i = 0; i < n; i++) {
            if (i == 1) touch();
            if (i > 1) sum += Lazy.x;
        }
        System.out.println(sum);
    }
    public static void main(String[] args) { loop(0); loop(1); loop(4); }
}

class CallBarrier {
    static int n = 1;
    static class Late { static int x = init(); static int init() { n = 9; return n; } }
    static int trigger() { return Late.x; }
    public static void main(String[] args) {
        int before = n;
        int during = trigger();
        System.out.println(before + "/" + during + "/" + n);
    }
}

class Leak {
    static A escaped;
    static class A {
        static int x = 5;
        static { escaped = new A(); if (x == 5) throw new Error("failed"); }
        int read() { return x; }
    }
    static class S {
        static int n = 6;
        static { T.touch(); if (n == 6) throw new Error("super"); }
    }
    static class T extends S { static void touch() {} static int get() { return S.n; } }
    public static void main(String[] args) {
        try { new A(); } catch (Error e) { System.out.println(e); }
        try { System.out.println(escaped.read()); } catch (Error e) { System.out.println(e); }
        try { new S(); } catch (Error e) { System.out.println(e); }
        try { System.out.println(T.get()); } catch (Error e) { System.out.println(e); }
    }
}

class Refs {
    static int m(String s) { System.out.println(s); return 1; }
    interface F { int x = m("F"); int f(); default void d() {} }
    interface G { int x = m("G"); int f(); }
    interface Build { C make(); }
    static class A { static int n = m("A"); static int a() { return n; } }
    static class B { static int n = m("B"); }
    static class C { static int n = m("C"); C() { m("ctor"); } }
    public static void main(String[] args) {
        F a = A::a;
        G b = () -> B.n;
        Build c = C::new;
        m("created");
        System.out.println(a.f() + b.f());
        c.make();
    }
}

class StaticRef {
    interface Take { void run(Integer n); }
    static class C {
        static { System.out.println("init"); }
        static void f(int i) { System.out.println(i); }
    }
    public static void main(String[] args) {
        Take t = C::f;
        try { t.run(null); } catch (Throwable e) { System.out.println(e.getClass().getName()); }
        t.run(7);
    }
}

class FailHost {
    static Runnable ref;
    static class Host {
        static {
            ref = () -> System.out.println("ran");
            if (ref != null) throw new IllegalStateException();
        }
    }
    public static void main(String[] args) {
        try { new Host(); } catch (Throwable t) { System.out.println(t); }
        try { ref.run(); } catch (Throwable t) { System.out.println(t); }
    }
}

class Nested {
    static int note(String s) { System.out.println(s); return 7; }
    static class Outer {
        static int o = note("outer");
        static class N { static int n = note("nested"); }
        class I { static int i = note("inner"); I() { note("ctor"); } }
        N get() { note("get"); return null; }
        static N ref;
    }
    static class Separate {
        static { note("separate"); }
        static class N { static int n = note("independent"); }
    }
    public static void main(String[] args) {
        System.out.println(Separate.N.n);
        Outer outer = new Outer();
        System.out.println(outer.get().n);
        System.out.println(outer.ref.n);
        outer.new I();
    }
}

class Switches {
    static int m(String s) { System.out.println(s); return 5; }
    enum E { A, B; E() { m("constant"); } static { m("enum"); } }
    enum Other { V; static { m("other"); } }
    record R(int x) { static int a = m("record"); R { m("body"); } }
    static int pick(E e) { return switch(e) { case A -> 1; case B -> 2; }; }
    static int second(Other e) { return switch(e) { case V -> 3; }; }
    static int text(String s) { return switch(s) { case "FB" -> 1; case "Ea" -> 2; default -> 3; }; }
    public static void main(String[] args) {
        System.out.println(text("Ea"));
        try { pick(null); } catch (NullPointerException e) { m("null"); }
        System.out.println(pick(E.B));
        System.out.println(second(Other.V));
        System.out.println(new R[1].length);
        System.out.println(new R(m("arg")).x());
    }
}

class Mapping {
    static int one(One v) { return switch(v) { case X -> 1; default -> 2; }; }
    static int two(Two v) { return switch(v) { case X -> 3; default -> 4; }; }
    public static void main(String[] args) {
        try { one(null); } catch (NullPointerException e) { System.out.println("null"); }
        System.out.println(one(One.X));
        System.out.println(two(Two.X));
    }
}
enum One { X,Y; static { System.out.println("One"); } }
enum Two { X,Y; static { System.out.println("Two"); } }

class MapFail {
    static int one(FirstE v) { return switch (v) { case X -> 1; default -> 2; }; }
    static int two(SecondE v) { return switch (v) { case X -> 3; default -> 4; }; }
    public static void main(String[] args) {
        for (int i = 0; i < 2; i++) {
            try { System.out.println(one(FirstE.X)); } catch (Throwable t) { System.out.println(t); }
        }
    }
}
enum FirstE { X, Y; static { System.out.println("FirstE"); } }
enum SecondE { X, Y; static { if (X != null) throw new IllegalArgumentException("fail"); } }

class EnumTable {
    enum E { X; static { if (X != null) throw new IllegalStateException("fail"); } }
    public static void main(String[] args) {
        for (int i = 0; i < 2; i++) {
            try { System.out.println(E.class.getEnumConstants() == null); }
            catch (Throwable t) { System.out.println(t); }
        }
    }
}

