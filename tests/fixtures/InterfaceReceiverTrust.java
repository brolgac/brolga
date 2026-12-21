// Bad is replaced, and so is Special, by class files javac cannot produce. Both hand an object
// that implements nothing to code that declares an interface. See the test.
public class InterfaceReceiverTrust {
    static int takes(Greets g) {
        return g.length();
    }

    interface Case {
        Object run();
    }

    static void report(String name, Case body) {
        try {
            System.out.println(name + ": " + body.run());
        } catch (IncompatibleClassChangeError e) {
            System.out.println(name + " threw " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        Object wrong = new Wrong();
        report("parameter", () -> Bad.pass(wrong));
        report("array", () -> Bad.pass(new int[1]));
        report("null", () -> {
            try {
                return Bad.pass(null);
            } catch (NullPointerException e) {
                return "NullPointerException";
            }
        });
        report("implementer", () -> Bad.pass(new Impl()));
        report("getClass", () -> Bad.classOf(wrong));
        report("toString", () -> Bad.text(wrong));
        report("private, own receiver", () -> Special.call(new SpecialImpl()));
        report("private", () -> Special.call(wrong));
    }
}

interface Greets {
    int length();
}

class Impl implements Greets {
    String text = "four";

    public int length() {
        return text.length();
    }
}

class Wrong {
    long value = 0x4141414141414141L;
}

class Bad {
    static int pass(Object o) {
        return 0;
    }

    static Object classOf(Object o) {
        return null;
    }

    static String text(Object o) {
        return null;
    }
}

interface Special {
    static int call(Object o) {
        return 0;
    }
}

class SpecialImpl implements Special {}
