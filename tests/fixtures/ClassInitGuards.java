// Where the facts a class initialization guard establishes may and may not reach: not into the
// handler of a guard that threw, not above the guard of a load in a loop, and not across an
// activation that ran while the class was being initialized. `new` initializes before it
// evaluates its constructor's arguments. The entry class and its program superclass are
// initialized before main. A class's default-method interfaces start only after its superclass
// initializer has run, and a default or private method of an interface can run before the
// interface has started.
public class ClassInitGuards extends ClassInitGuardsBase implements ClassInitGuardsDefaults {
    static boolean fail = true;

    static int mark(String what, int value) {
        System.out.println(what);
        return value;
    }

    /** The superclass initializer of S runs while S has started and I has not. */
    static class Window {
        interface I {
            int X = mark("Window.I init", 7);

            default void d() {
            }
        }

        static class C {
            static {
                System.out.println("Window.C init, S.read=" + S.read());
            }
        }

        static class S extends C implements I {
            static int read() {
                return I.X;
            }
        }
    }

    /** Two default-method interfaces, initialized in declaration order after the superclass. */
    static class Order {
        interface I1 {
            int A = mark("Order.I1 init", 1);

            default void d1() {
            }
        }

        interface I2 {
            int B = mark("Order.I2 init", 2);

            default void d2() {
            }
        }

        static class C {
            static int c = mark("Order.C init", 3);

            static {
                System.out.println("Order.C sees S.read=" + S.read());
            }
        }

        static class S extends C implements I1, I2 {
            static int s = mark("Order.S init", 4);

            static int read() {
                return I1.A + I2.B;
            }
        }
    }

    /** A default and a private method of I run on an object whose class is in progress. */
    static class Defaults {
        interface I {
            int X = mark("Defaults.I init", 7);

            default int d() {
                return X;
            }

            private int p() {
                return X + 1;
            }

            default int viaPrivate() {
                return p();
            }
        }

        static class C {
            static {
                S s = new S();
                System.out.println("Defaults.C init, d=" + s.d() + " p=" + s.viaPrivate());
            }
        }

        static class S extends C implements I {
        }
    }

    /**
     * A loop in the superclass initializer first reads the interface's static on its second
     * iteration, through a static method of the implementing class.
     */
    static class Hoist {
        interface Shape {
            int SIDES = mark("Hoist.Shape init", 4);

            default int sides() {
                return SIDES;
            }
        }

        static class Drawn {
            static {
                int total = 0;
                for (int i = 0; i < 3; i++) {
                    if (i > 0) {
                        total += Square.read();
                    }
                }
                System.out.println("Hoist.Drawn total=" + total);
            }
        }

        static class Square extends Drawn implements Shape {
            static int read() {
                return Shape.SIDES;
            }
        }
    }

    static class Failing {
        static int x = make();

        static int make() {
            System.out.println("Failing init");
            if (fail) {
                throw new IllegalStateException("failing");
            }
            return 5;
        }
    }

    /**
     * The handler and the join after it must not treat Failing as initialized. Each read comes
     * first in its region, so its guard is the first operation there that can throw.
     */
    static void handlerEdge() {
        try {
            int first = Failing.x;
            System.out.println("first read " + first);
        } catch (Throwable t) {
            System.out.println("first: " + t);
            try {
                int again = Failing.x;
                System.out.println("handler read " + again);
            } catch (Throwable t2) {
                System.out.println("handler: " + t2);
            }
        }
        int last = Failing.x;
        System.out.println("join read " + last);
    }

    static class Late {
        static int v = make();

        static int make() {
            System.out.println("Late init");
            return 42;
        }
    }

    /** Late.v must not be read before its guard, which runs on the third iteration. */
    static int conditionalFirstUse(int n) {
        int sum = 0;
        for (int i = 0; i < n; i++) {
            System.out.println("iteration " + i);
            if (i == 2) {
                sum += Late.v;
            } else {
                sum += 1;
            }
        }
        return sum;
    }

    static class Cyclic {
        static int x;

        static {
            System.out.println("Cyclic init reads " + Reader.read());
            x = 9;
            System.out.println("Cyclic init done");
        }
    }

    static class Reader {
        static int read() {
            return Cyclic.x;
        }
    }

    /** Reader.read sees the default inside Cyclic's initializer and 9 after it. */
    static void readsAcrossInit() {
        for (int i = 0; i < 3; i++) {
            System.out.println("loop " + i + " reads " + Reader.read());
        }
    }

    static class Built {
        static {
            System.out.println("Built init");
        }

        Built(int arg) {
            System.out.println("Built constructor " + arg);
        }
    }

    static int argument() {
        System.out.println("argument evaluated");
        return 7;
    }

    static class Elsewhere {
        static int read() {
            return ClassInitGuardsBase.base + (fail ? 1 : 0);
        }
    }

    public static void main(String[] args) {
        System.out.println("base read " + Elsewhere.read());
        runHandlerEdge();
        System.out.println("sum " + conditionalFirstUse(4));
        readsAcrossInit();
        new Built(argument());
        new Window.S();
        new Order.S();
        new Defaults.S();
        new Hoist.Square();
    }

    static void runHandlerEdge() {
        try {
            handlerEdge();
        } catch (Throwable t) {
            System.out.println("join: " + t);
        }
    }
}

class ClassInitGuardsBase {
    static int base = start();

    static int start() {
        System.out.println("base init, defaults " + ClassInitGuardsDefaults.Y);
        return 7;
    }
}

interface ClassInitGuardsDefaults {
    int Y = ClassInitGuards.mark("defaults init", 8);

    default void d() {
    }
}
