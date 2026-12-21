// Field and parameter nullness facts. With no argument, runs every scenario; with one, runs that
// scenario alone, so a test that breaks one premise can run the program where it matters.
public class FieldFacts {
    public static void main(String[] args) {
        String only = args.length > 0 ? args[0] : null;
        if (only == null || only.equals("written")) written();
        if (only == null || only.equals("leak")) leak();
        if (only == null || only.equals("superRead")) superRead();
        if (only == null || only.equals("early")) early();
        if (only == null || only.equals("selfRead")) selfRead();
        if (only == null || only.equals("delegate")) delegate();
        if (only == null || only.equals("aliasStore")) aliasStore();
        if (only == null || only.equals("aliasMerge")) aliasMerge();
        if (only == null || only.equals("statics")) statics();
        if (only == null || only.equals("staticCycle")) staticCycle();
        if (only == null || only.equals("clinitThrows")) clinitThrows();
        if (only == null || only.equals("params")) params();
        if (only == null || only.equals("nestmate")) nestmate();
        if (only == null || only.equals("streams")) streams();
    }

    // --- Instance fields ---

    // Every write stores a new object, and the one constructor assigns it first.
    static final class Box {
        StringBuilder value;

        Box() {
            value = new StringBuilder("box");
        }

        void reset() {
            value = new StringBuilder();
        }
    }

    // One write stores null.
    static final class MaybeBox {
        StringBuilder value;

        MaybeBox() {
            value = new StringBuilder("maybe");
        }

        void clear() {
            value = null;
        }
    }

    static void written() {
        Box b = new Box();
        System.out.println(b.value.length());
        b.reset();
        System.out.println(b.value.length());
        MaybeBox m = new MaybeBox();
        System.out.println(m.value.length());
        m.clear();
        System.out.println(m.value == null);
    }

    // `this` escapes before the store.
    static final class Leak {
        static Leak last;
        final String name;

        Leak() {
            last = this;
            peek();
            name = "leak";
        }

        static void peek() {
            System.out.println("leak sees null: " + (last.name == null));
        }
    }

    static void leak() {
        System.out.println(new Leak().name);
    }

    // The superclass constructor calls an override that reads a field the subclass assigns after
    // `super()`.
    static class Base {
        Base() {
            show();
        }

        void show() {}
    }

    static final class Late extends Base {
        final String label;

        Late() {
            super();
            label = "late";
        }

        @Override
        void show() {
            System.out.println("late sees null: " + (label == null));
        }
    }

    static void superRead() {
        System.out.println(new Late().label);
    }

    // The subclass assigns its field before `super()`, so the override sees the value.
    static final class Early extends Base {
        final String label;

        Early() {
            label = "early";
            super();
        }

        @Override
        void show() {
            System.out.println("early sees " + label.length());
        }
    }

    static void early() {
        System.out.println(new Early().label);
    }

    // The constructor reads the field on a path that throws before the store.
    static final class SelfRead {
        String text;

        SelfRead(boolean fail) {
            if (fail) {
                System.out.println("self sees null: " + (text == null));
                throw new IllegalStateException("no text");
            }
            text = "self";
        }
    }

    static void selfRead() {
        try {
            new SelfRead(true);
        } catch (IllegalStateException e) {
            System.out.println(e.getMessage());
        }
        System.out.println(new SelfRead(false).text);
    }

    // One constructor delegates to another that assigns the field only on one path.
    static final class Delegating {
        String tag;

        Delegating() {
            this(0);
        }

        Delegating(int kind) {
            if (kind == 1) {
                tag = "one";
            }
        }

        Delegating(boolean named) {
            this(1);
            tag = "named";
        }
    }

    static void delegate() {
        // Read through an array, so no pass replaces the objects with their fields.
        Delegating[] all = {new Delegating(), new Delegating(1), new Delegating(true)};
        for (Delegating d : all) {
            System.out.println(d.tag == null ? "no tag" : d.tag);
        }
    }

    // A local that held `this` is reassigned on one path before the store, so on that path the
    // store writes the other object. The reassignment is in its own block, so the load of `t`
    // stays a load of a slot that held `this`.
    static final class AliasStore {
        String f;

        AliasStore() {
            f = "plain";
        }

        AliasStore(AliasStore other, boolean self) {
            AliasStore t = this;
            if (!self) {
                t = other;
            }
            t.f = "x";
        }
    }

    // The store's receiver is `this` on one path and another object on the other.
    static final class AliasMerge {
        String f;

        AliasMerge() {
            f = "plain";
        }

        AliasMerge(AliasMerge other, boolean self) {
            AliasMerge t = self ? this : other;
            t.f = "x";
        }
    }

    static void aliasStore() {
        try {
            System.out.println(new AliasStore(new AliasStore(), false).f.length());
        } catch (NullPointerException e) {
            System.out.println("alias store: NullPointerException");
        }
    }

    static void aliasMerge() {
        try {
            System.out.println(new AliasMerge(new AliasMerge(), false).f.length());
        } catch (NullPointerException e) {
            System.out.println("alias merge: NullPointerException");
        }
    }

    // --- Static fields ---

    // A constructor that runs no other code, which a static initializer may call before its store.
    static final class Token {
        final int id;

        Token(int id) {
            this.id = id;
        }
    }

    static final class Registry {
        static final Token NAMES = new Token(5);
        static StringBuilder later;

        static void fill() {
            later = new StringBuilder("later");
        }
    }

    static void statics() {
        System.out.println(Registry.NAMES.id);
        System.out.println(Registry.later == null);
        Registry.fill();
        System.out.println(Registry.later.length());
    }

    // `Cycle`'s initializer runs `Peeker.peek()` before its store, and `peek` reads the field
    // while `Cycle` is still being initialized.
    static final class Cycle {
        static final Token VALUE;

        static {
            Peeker.peek();
            VALUE = new Token(6);
        }
    }

    static final class Peeker {
        static void peek() {
            System.out.println("cycle sees null: " + (Cycle.VALUE == null));
        }
    }

    static void staticCycle() {
        System.out.println(Cycle.VALUE.id);
    }

    // The initializer fails before its store. Later reads throw instead of seeing null.
    static final class Broken {
        static final Token VALUE;

        static {
            int[] none = new int[0];
            if (none.length == 0) {
                none[1] = 1;
            }
            VALUE = new Token(7);
        }
    }

    static final class BrokenReader {
        static int read() {
            return Broken.VALUE.id;
        }
    }

    static void clinitThrows() {
        try {
            System.out.println(Broken.VALUE.id);
        } catch (ExceptionInInitializerError e) {
            System.out.println("first: " + e.getCause().getClass().getName());
        }
        try {
            System.out.println(BrokenReader.read());
        } catch (NoClassDefFoundError e) {
            System.out.println("second: " + e.getClass().getName());
        }
    }

    // The runtime stores `setOut`'s argument into `System.out`, which `System`'s initializer
    // assigns a non-null stream.
    static void streams() {
        java.io.PrintStream saved = System.out;
        System.setOut(null);
        boolean gone = System.out == null;
        System.setOut(saved);
        System.out.println("out was null: " + gone);
    }

    // --- Parameters ---

    private static int measure(StringBuilder sb) {
        return sb.length();
    }

    private static boolean absent(StringBuilder sb) {
        return sb == null;
    }

    static void params() {
        System.out.println(measure(new StringBuilder("ab")) + measure(new StringBuilder("c")));
        System.out.println(absent(new StringBuilder()) + " " + absent(null));
    }

    // A nestmate calls a private method with `invokevirtual`, which a subclass's method of the
    // same name and descriptor keeps the resolver from tying to one body. The switch keeps the
    // method too large to inline, so it runs its own entry.
    static class Outer {
        private void secret(String s) {
            int kind;
            switch (s == null ? 0 : s.length() % 9) {
                case 0: kind = 0; break;
                case 1: kind = 1; break;
                case 2: kind = 2; break;
                case 3: kind = 3; break;
                case 4: kind = 4; break;
                case 5: kind = 5; break;
                case 6: kind = 6; break;
                case 7: kind = 7; break;
                default: kind = 8; break;
            }
            System.out.println("secret null: " + (s == null) + " " + kind);
        }

        void direct() {
            secret("direct");
        }
    }

    static final class OuterSub extends Outer {
        void secret(String s) {
            System.out.println("sub " + s);
        }
    }

    static final class Nest {
        static void call(Outer o) {
            o.secret(null);
        }
    }

    static void nestmate() {
        Outer o = new Outer();
        o.direct();
        Nest.call(o);
        new OuterSub().secret("x");
    }
}
