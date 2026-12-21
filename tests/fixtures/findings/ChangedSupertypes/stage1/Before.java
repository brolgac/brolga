class Base {
    String m() {
        return "old";
    }
}

class Sub extends Base {
    String m() {
        return super.m();
    }
}

class Leaf extends Sub {}

interface Face {
    default String f() {
        return "old";
    }
}

class Impl implements Face {
    public String f() {
        return Face.super.f();
    }
}

interface Narrow extends Face {}

abstract class Middle implements Face {}

interface Maker extends Face {
    String make();
}

interface Getter {
    String get(Impl impl);
}

enum Shade implements Face {
    DARK
}

class Failure extends RuntimeException implements Face {}

class Calls {
    static String subclass() {
        return new Sub().m();
    }

    static String implementer() {
        return new Impl().f();
    }

    static String grandchild(Leaf leaf) {
        return leaf.m();
    }

    static String throughInterface(Narrow narrow) {
        return narrow.f();
    }

    static String throughAbstract(Middle middle) {
        return middle.f();
    }

    static Object typeTest(Object o) {
        return o instanceof Impl;
    }

    static Object arrayOf() {
        return new Impl[1][1];
    }

    static String lambda() {
        Maker maker = () -> "made";
        return maker.make();
    }

    static String reference() {
        Getter getter = Impl::f;
        return getter.get(null);
    }

    // Only the switch's bootstrap arguments name the class.
    static String switchLabel(Object o) {
        return switch (o) {
            case Leaf _ -> "leaf";
            default -> "other";
        };
    }

    static String enumLabel(Object o) {
        return switch (o) {
            case Shade.DARK -> "dark";
            default -> "other";
        };
    }

    static String ready() {
        return "ready";
    }

    // Only the exception table names the class.
    static String catching() {
        try {
            return ready();
        } catch (Failure e) {
            return "caught";
        }
    }

    // Only the lambda's method types name the class.
    static Object lambdaType() {
        java.util.function.Consumer<Leaf> sink = leaf -> {};
        return sink;
    }
}
