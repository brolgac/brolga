// The shapes the callers are compiled against. Stage 2 recompiles the shapes alone, so every
// caller here keeps the instructions javac chose for these.

class NowInterface {
    public boolean flag() {
        return false;
    }

    public int plus(int a, int b) {
        return a + b;
    }

    // The later version does not declare it, so only `Object` does.
    public int hashCode() {
        return 31;
    }

    int field = 7;
}

class NowInterfaceMaker {
    static NowInterface make() {
        return new NowInterface();
    }
}

interface NowClass {
    String greet();
}

class NowClassMaker {
    static NowClass make() {
        return () -> "old";
    }
}

class StaticOwnerNowInterface {
    static String hello() {
        return "old hello";
    }
}

interface StaticOwnerNowClass {
    static String hi() {
        return "old hi";
    }
}

class Methods {
    static String wasStatic(int x) {
        return "old";
    }

    String wasInstance(int x) {
        return "old";
    }
}

interface Face {
    default String wasDefault() {
        return "old";
    }

    static String wasStatic() {
        return "old";
    }
}

class FaceImpl implements Face {}

class Parent {
    String name() {
        return "old";
    }
}

class Child extends Parent {
    String callSuper() {
        return super.name();
    }
}

class Fields {
    static int si = 1;
    static long sl = 2;
    static String sr = "three";
    int ii = 4;
    long il = 5;
    String ir = "six";
}

class LoudMethod {
    static void poke() {}
}

class LoudField {
    static int value = 1;
}

class Heir extends Methods {}

class HeirFields extends Fields {}

interface SuperFace {
    default String viaSuper() {
        return "old";
    }
}

class SuperFaceImpl implements SuperFace {
    String callSuper() {
        return SuperFace.super.viaSuper();
    }
}

class ClassGone {
    static String m() {
        return "old";
    }
}

class Holder {
    final String text;

    Holder(String text) {
        this.text = text;
    }
}

class Derived extends Holder {
    Derived() {
        super(Methods.wasStatic(0));
    }
}

class InInit {
    static {
        Methods.wasStatic(0);
    }

    static void touch() {}
}

class Calls {
    static String inheritedStatic() {
        return Heir.wasStatic(0);
    }

    static String inheritedStaticField() {
        return "" + HeirFields.si;
    }

    static String inheritedInstanceField() {
        return "" + new HeirFields().ii;
    }

    static String interfaceSuperNowStatic() {
        return new SuperFaceImpl().callSuper();
    }

    static String methodGoneToo() {
        return ClassGone.m();
    }

    static String betweenNewAndInit() {
        return new Holder(Methods.wasStatic(0)).text;
    }

    static String betweenNewStringAndInit() {
        return new String(Methods.wasStatic(0));
    }

    static String inTryBetweenNewAndInit() {
        int kept = 40;
        try {
            kept++;
            return new Holder(Methods.wasStatic(0)).text;
        } catch (LinkageError e) {
            return "caught " + (kept + 1);
        }
    }

    static String beforeSuper() {
        return new Derived().text;
    }

    static String inClassInit() {
        InInit.touch();
        return "initialized";
    }

    static String inEndlessLoop() {
        while (true) {
            Fields.si++;
        }
    }

    static String inLoopAfter(int n) {
        int total = 0;
        for (int i = 0; i < n; i++) {
            if (i == 3) {
                total += Fields.si;
            }
            total += i;
        }
        return "" + total;
    }

    static String inOneArm(boolean take) {
        int x = take ? Fields.si : 5;
        return "x " + x;
    }

    static synchronized String inSynchronizedMethod() {
        return StaticOwnerNowClass.hi();
    }

    static int arg(int n) {
        System.out.println("  argument " + n);
        return n;
    }

    static Methods receiver(Methods m) {
        System.out.println("  receiver");
        return m;
    }

    static String virtualOnInterface(NowInterface r) {
        return "" + r.flag();
    }

    static String virtualWithArguments(NowInterface r) {
        return "" + r.plus(arg(1), arg(2));
    }

    static String virtualObjectMethodOnInterface(NowInterface r) {
        return "" + r.equals(r);
    }

    static String inheritedFromObjectOnInterface(NowInterface r) {
        return "" + r.hashCode();
    }

    static String getFieldOfNowInterface(NowInterface r) {
        return "" + r.field;
    }

    static String interfaceOnClass(NowClass g) {
        return g.greet();
    }

    static String interfaceObjectMethodOnClass(NowClass g) {
        return "" + g.equals(g);
    }

    static String staticOnNowInterface() {
        return StaticOwnerNowInterface.hello();
    }

    static String staticOnNowClass() {
        return StaticOwnerNowClass.hi();
    }

    static String staticNowInstance() {
        return Methods.wasStatic(arg(3));
    }

    static String instanceNowStatic(Methods m) {
        return receiver(m).wasInstance(arg(4));
    }

    static String defaultNowStatic(Face f) {
        return f.wasDefault();
    }

    static String interfaceStaticNowInstance() {
        return Face.wasStatic();
    }

    static String superNowStatic(Child c) {
        return c.callSuper();
    }

    static String getStaticInt() {
        return "" + Fields.si;
    }

    static String getStaticLong() {
        return "" + Fields.sl;
    }

    static String getStaticRef() {
        return Fields.sr;
    }

    static String putStaticInt() {
        Fields.si = arg(5);
        return "stored";
    }

    static String putStaticLong() {
        Fields.sl = arg(6);
        return "stored";
    }

    static String putStaticRef() {
        Fields.sr = "x" + arg(7);
        return "stored";
    }

    static String getInstanceInt(Fields f) {
        return "" + f.ii;
    }

    static String getInstanceLong(Fields f) {
        return "" + f.il;
    }

    static String getInstanceRef(Fields f) {
        return f.ir;
    }

    static String putInstanceInt(Fields f) {
        f.ii = arg(8);
        return "stored";
    }

    static String putInstanceLong(Fields f) {
        f.il = arg(9);
        return "stored";
    }

    static String putInstanceRef(Fields f) {
        f.ir = "x" + arg(10);
        return "stored";
    }

    static String pokeLoud() {
        LoudMethod.poke();
        return "poked";
    }

    static String readLoud() {
        return "" + LoudField.value;
    }

    static String caughtInPlace(NowInterface r) {
        int seen = 0;
        try {
            seen = 1;
            r.flag();
            seen = 2;
        } catch (IncompatibleClassChangeError e) {
            return "caught in place, seen " + seen;
        } finally {
            System.out.println("  finally");
        }
        return "not thrown, seen " + seen;
    }

    // Only the handler uses `held`, so it alone keeps the object while the error is allocated.
    static String keptForHandler(NowInterface r, int n) {
        StringBuilder held = new StringBuilder("held ").append(n);
        try {
            r.flag();
            return "not thrown";
        } catch (IncompatibleClassChangeError e) {
            return held.toString();
        }
    }

    static String inLoop(NowInterface r) {
        int thrown = 0;
        for (int i = 0; i < 2000; i++) {
            try {
                r.flag();
            } catch (LinkageError e) {
                thrown++;
            }
        }
        return "thrown " + thrown;
    }

    static String onlyWhenAsked(boolean ask, NowInterface r) {
        if (ask) {
            return "" + r.flag();
        }
        return "not asked";
    }
}

class ReachesNested extends other.Outer {
    static String run() {
        return Nested.go();
    }
}
