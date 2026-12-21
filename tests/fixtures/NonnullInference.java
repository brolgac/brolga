/**
 * User methods whose results the null-check pass can prove non-null, and some it must not use: a
 * path that returns null, an overriding method that returns null, interface calls, recursion, and
 * two virtual calls whose selected method is declared outside the owner's subtypes.
 * Each result is dereferenced or compared with null, so a wrong proof would change the output.
 */
public class NonnullInference {
    interface Shape {
        String name();
    }

    static final class Square implements Shape {
        public String name() {
            return "square";
        }
    }

    static final class Hole implements Shape {
        public String name() {
            return null;
        }
    }

    static class Base {
        String label() {
            return "base";
        }
    }

    static class Derived extends Base {
        @Override
        String label() {
            return null;
        }
    }

    // `H.m` on a `B` selects `A.m`, a class that is not a subtype of `H`.
    interface H {
        default String m() {
            return "default";
        }
    }

    static class A {
        public String m() {
            return null;
        }
    }

    static class B extends A implements H {}

    static class K implements H {}

    interface I {
        default String m() {
            return "default";
        }
    }

    // `D.m` resolves to `I.m`, but on an `F` it selects `J.m`, which no subtype of `D` declares.
    interface J extends I {
        @Override
        default String m() {
            return null;
        }
    }

    abstract static class D implements I {}

    static final class F extends D implements J {}

    static final class G extends D {}

    static StringBuilder fresh(int n) {
        return new StringBuilder().append(n);
    }

    static StringBuilder described(int n) {
        return fresh(n).append('!');
    }

    static String maybe(boolean present) {
        return present ? "yes" : null;
    }

    static String countdown(int n) {
        return n == 0 ? "done" : countdown(n - 1);
    }

    static Object pick(boolean first) {
        return first ? "a" : Integer.valueOf(7);
    }

    static String fail(String why) {
        throw new IllegalStateException(why);
    }

    static String show(Object o) {
        return o == null ? "null" : o.toString();
    }

    public static void main(String[] args) {
        boolean many = args.length > 5;
        System.out.println("fresh " + fresh(3).length());
        System.out.println("described " + (described(4) == null) + " " + described(5).length());
        System.out.println("maybe " + show(maybe(many)) + " " + (maybe(!many) == null));
        System.out.println("maybe absent " + (maybe(many) == null));
        System.out.println("countdown " + countdown(3).length());
        System.out.println("pick " + pick(many).hashCode() + " " + (pick(!many) != null));
        Shape[] shapes = {new Square(), new Hole()};
        for (Shape s : shapes) {
            System.out.println("shape " + show(s.name()));
        }
        Base[] bases = {new Base(), new Derived()};
        for (Base b : bases) {
            System.out.println("label " + show(b.label()) + " " + (b.label() == null));
        }
        H[] hs = {new B(), new K()};
        for (H h : hs) {
            System.out.println("interface owner " + show(h.m()) + " " + (h.m() == null));
        }
        D[] ds = {new F(), new G()};
        for (D d : ds) {
            System.out.println("interface declarer " + show(d.m()) + " " + (d.m() == null));
        }
        try {
            System.out.println(fail("no").length());
        } catch (IllegalStateException e) {
            System.out.println("fail " + e.getMessage());
        }
    }
}
