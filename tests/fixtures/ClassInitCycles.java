// Initialization already in progress on the running thread is not re-entered (JLS 12.4.2), so a
// cycle reads default values. Each class prints what it saw when its initializer finished.
public class ClassInitCycles {
    static class A {
        static int a = B.b + 1;

        static {
            System.out.println("A: a=" + a + " B.b=" + B.b);
        }
    }

    static class B {
        static int b = A.a + 10;

        static {
            System.out.println("B: b=" + b + " A.a=" + A.a);
        }
    }

    static class X {
        static int x = Y.y + 1;

        static {
            System.out.println("X: x=" + x);
        }
    }

    static class Y {
        static int y = Z.z + 1;

        static {
            System.out.println("Y: y=" + y);
        }
    }

    static class Z {
        static int z = X.x + 100;

        static {
            System.out.println("Z: z=" + z);
        }
    }

    // The subclass starts first: initializing it initializes the superclass, which reads the
    // subclass's static before the subclass's initializer has run.
    static class P {
        static int p = 5;
        static int seen = Q.q;

        static {
            System.out.println("P: p=" + p + " seen Q.q=" + seen);
        }
    }

    static class Q extends P {
        static int q = 7;

        static {
            System.out.println("Q: q=" + q + " P.p=" + p);
        }
    }

    // The superclass starts first: it initializes the subclass, which runs to completion.
    static class P2 {
        static int p = 5;
        static int seen = Q2.q;

        static {
            System.out.println("P2: p=" + p + " seen Q2.q=" + seen);
        }
    }

    static class Q2 extends P2 {
        static int q = 7;

        static {
            System.out.println("Q2: q=" + q + " P2.p=" + p);
        }
    }

    // A static method called from the initializer runs while the class is in progress.
    static class Self {
        static final Self INSTANCE = new Self();
        static final int LIMIT = Integer.parseInt("3");
        final int limit;

        Self() {
            limit = LIMIT;
        }

        static int twice() {
            return LIMIT * 2;
        }

        static int early = twice();

        static {
            System.out.println("Self: instance limit=" + INSTANCE.limit + " early=" + early + " LIMIT=" + LIMIT);
        }
    }

    // An interface cycle through a default-method superinterface.
    interface I {
        int I_VALUE = C.C_VALUE + 1;

        default int i() {
            return I_VALUE;
        }
    }

    static class C implements I {
        static int C_VALUE = 40;

        static {
            System.out.println("C: C_VALUE=" + C_VALUE + " I_VALUE=" + I_VALUE);
        }
    }

    public static void main(String[] args) {
        System.out.println("A.a=" + A.a + " B.b=" + B.b);
        System.out.println("Y.y=" + Y.y + " X.x=" + X.x + " Z.z=" + Z.z);
        System.out.println("Q.q=" + Q.q + " P.seen=" + P.seen);
        System.out.println("P2.p=" + P2.p + " P2.seen=" + P2.seen);
        System.out.println("Self.early=" + Self.early);
        System.out.println("C=" + new C().i() + " " + C.C_VALUE);
    }
}
