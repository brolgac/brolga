
import java.util.function.Supplier;

// Which operations initialize a class or interface (JLS 12.4.1), probed on the JVM. Each step
// prints the initializers it ran, in order.
public class ClassInitTriggers {
    interface IntSource {
        int get();
    }

    static final StringBuilder LOG = new StringBuilder();

    static int note(String s) {
        LOG.append(s).append(' ');
        return 1;
    }

    static void step(String label) {
        System.out.println(label + ": [" + LOG.toString().trim() + "]");
        LOG.setLength(0);
    }

    static {
        note("ClassInitTriggers");
    }

    static class Const {
        static final int C = 5;
        static final String S = "s";

        static {
            note("Const");
        }
    }

    static class NonConst {
        static final int N = Integer.parseInt("7");

        static {
            note("NonConst");
        }
    }

    static class Writer {
        static int w;

        static {
            note("Writer");
        }
    }

    static class StaticM {
        static int m(int x) {
            return x;
        }

        static {
            note("StaticM");
        }
    }

    static class Newed {
        static {
            note("Newed");
        }
    }

    static class Arr {
        static {
            note("Arr");
        }
    }

    static class Lit {
        static {
            note("Lit");
        }
    }

    static class Super {
        static int sf = note("Super.sf");

        static {
            note("Super");
        }
    }

    static class Sub extends Super {
        static {
            note("Sub");
        }
    }

    static class SuperM {
        static int sm() {
            return 2;
        }

        static {
            note("SuperM");
        }
    }

    static class SubM extends SuperM {
        static {
            note("SubM");
        }
    }

    interface NoDefault {
        int X = note("NoDefault");

        void f();
    }

    interface WithDefault {
        int Y = note("WithDefault");

        default void g() {}
    }

    interface ChildOfDefault extends WithDefault {
        int Z = note("ChildOfDefault");
    }

    static class Impl implements NoDefault, ChildOfDefault {
        public void f() {}

        static {
            note("Impl");
        }
    }

    interface IStatic {
        int V = note("IStatic");

        static int sm() {
            return 3;
        }
    }

    interface IField {
        int F = note("IField");
    }

    interface ISub extends IField {
        int G = note("ISub");
    }

    static class MRef {
        static int target() {
            return 9;
        }

        static {
            note("MRef");
        }
    }

    static class CastT {
        static {
            note("CastT");
        }
    }

    enum Color {
        RED,
        GREEN;

        static {
            note("Color");
        }

        Color() {
            note("Color()");
        }
    }

    enum Op {
        PLUS {
            int apply(int a, int b) {
                return a + b;
            }
        };

        abstract int apply(int a, int b);

        static {
            note("Op");
        }
    }

    enum Suit {
        CLUBS,
        HEARTS;

        static {
            note("Suit");
        }
    }

    static class SuperD {
        static {
            note("SuperD");
        }
    }

    interface DefaultI {
        int D = note("DefaultI");

        default void d() {}
    }

    static class Ordered extends SuperD implements DefaultI {
        static {
            note("Ordered");
        }
    }

    interface PrivI {
        int P = note("PrivI");

        private void p() {}

        default void q() {
            p();
        }
    }

    static class UsesPrivI implements PrivI {
        static {
            note("UsesPrivI");
        }
    }

    interface StaticOnlyI {
        int SO = note("StaticOnlyI");

        static void s() {}
    }

    static class ImplStaticOnly implements StaticOnlyI {
        static {
            note("ImplStaticOnly");
        }
    }

    static class CtorRef {
        static {
            note("CtorRef");
        }
    }

    interface FnD {
        int X = note("FnD");

        int apply(int v);

        default int twice(int v) {
            return apply(apply(v));
        }
    }

    interface FnND {
        int X = note("FnND");

        int apply(int v);
    }

    static class Outer {
        static {
            note("Outer");
        }

        static class Inner {
            static int v = note("Inner.v");
        }
    }

    static class Twice {
        static int count;

        static {
            note("Twice");
        }
    }

    static int arg(String s) {
        note(s);
        return 1;
    }

    static String suitName(Suit s) {
        switch (s) {
            case CLUBS:
                return "c";
            default:
                return "other";
        }
    }

    public static void main(String[] args) {
        step("main entry");
        int c = Const.C;
        String s = Const.S;
        step("constant read");
        int n = NonConst.N;
        step("non-constant final read");
        Writer.w = arg("value");
        step("static write");
        StaticM.m(arg("argument"));
        step("static call");
        new Newed();
        step("new");
        Arr[] a = new Arr[3];
        step("array of class");
        Arr[][] a2 = new Arr[2][2];
        step("two-dimensional array of class");
        Class<?> k = Lit.class;
        step("class literal");
        String name = Lit.class.getName();
        step("class literal name");
        int x = Sub.sf;
        step("inherited static field through Sub");
        new Sub();
        step("new Sub");
        SubM.sm();
        step("inherited static method through SubM");
        new Impl();
        step("new Impl");
        int nd = NoDefault.X;
        step("NoDefault.X");
        IStatic.sm();
        step("interface static call");
        int g = ISub.G;
        step("ISub.G");
        int f = ISub.F;
        step("ISub.F, declared by IField");
        IntSource r = MRef::target;
        step("method reference created");
        r.get();
        step("method reference invoked");
        Object o = "x";
        boolean b = o instanceof CastT;
        step("instanceof");
        Object nul = null;
        CastT ct = (CastT) nul;
        step("cast of null");
        Color[] colors = null;
        step("enum array variable");
        Color color = Color.RED;
        step("enum constant");
        System.out.println(Color.values().length);
        step("values");
        System.out.println(Op.PLUS.apply(1, 2));
        step("enum constant with a body");
        System.out.println(suitName(Suit.HEARTS));
        step("switch on an enum");
        new Ordered();
        step("new Ordered");
        new UsesPrivI();
        step("new UsesPrivI");
        new ImplStaticOnly();
        step("new ImplStaticOnly");
        Supplier<CtorRef> ctor = CtorRef::new;
        step("constructor reference created");
        ctor.get();
        step("constructor reference invoked");
        FnD d = v -> v + 1;
        step("lambda for an interface with a default method");
        System.out.println(d.twice(1));
        FnND nd2 = v -> v + 1;
        step("lambda for an interface without one");
        System.out.println(nd2.apply(1));
        System.out.println(Outer.Inner.v);
        step("nested class");
        for (int i = 0; i < 3; i++) {
            Twice.count++;
        }
        step("loop over a static");
        System.out.println(Twice.count + " " + c + " " + s + " " + n + " " + x + " " + nd + " " + g
                + " " + f + " " + b + " " + (a.length + a2.length) + " " + (k != null) + " " + name
                + " " + (ct == null) + " " + (colors == null) + " " + color);
    }
}
