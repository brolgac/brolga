// The tests remove the class files whose names start with `Gone`. Each type test here names a
// type the program does not contain: a JDK type this class library lacks, or a class whose
// file is gone. Nothing can answer such a test, so each one is a finding.
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.sql.SQLException;
import java.util.function.Function;

public class AbsentTypeTests {
    public static void main(String[] args) {
        Object o = new Heard();
        System.out.println(Calls.typeTest(o));
        System.out.println(Calls.binding(o));
        System.out.println(Calls.arrayTest(o));
        System.out.println(Calls.cast(o));
        System.out.println(Calls.arrayCast(o));
        System.out.println(Calls.switchLabel(o));
        System.out.println(Calls.catching(args.length));
        System.out.println(Calls.lambda(o));
        System.out.println(Calls.goneTypeTest(o));
        System.out.println(Calls.goneArrayTest(o));
        System.out.println(Calls.goneCast(o));
        System.out.println(Calls.goneSwitchLabel(o));
        System.out.println(Calls.classTest(o));
        System.out.println(Calls.goneClassTest(o));
        System.out.println(Calls.goneClassFirst(o));
        System.out.println(Calls.goneArrayClassTest(o));
        System.out.println(Calls.goneClassPassed(o));
        System.out.println(CatchSite.goneCatching(args.length));
    }
}

// The JVM answers `true` here from the interface list of `Heard`, and so could the optimizer,
// which knows the exact class.
class ExactTypeTest {
    public static void main(String[] args) {
        Object o = new Heard();
        System.out.println(o instanceof ActionListener);
    }
}

// No object can be an instance of the caught type, so the optimizer could drop the handler.
class CatchOnly {
    public static void main(String[] args) {
        try {
            Calls.check(args.length);
            System.out.println("returned");
        } catch (GoneError e) {
            System.out.println("gone");
        }
    }
}

class Heard implements ActionListener {
    @Override
    public void actionPerformed(ActionEvent e) {}
}

// Verification resolves the catch type before any method of this class runs.
class CatchSite {
    // Two kinds of range share one handler, which is reported once.
    static int goneCatching(int n) {
        try {
            Calls.check(n);
            if (n == 0) {
                return 0;
            }
            Calls.check(n);
        } catch (GoneError e) {
            return 1;
        }
        return 2;
    }
}

class Calls {
    static boolean typeTest(Object o) {
        return o instanceof ActionListener;
    }

    static boolean binding(Object o) {
        return o instanceof ActionListener a && a != o;
    }

    static boolean arrayTest(Object o) {
        return o instanceof ActionListener[];
    }

    static Object cast(Object o) {
        return (ActionListener) o;
    }

    static Object arrayCast(Object o) {
        return (ActionListener[][]) o;
    }

    static int switchLabel(Object o) {
        return switch (o) {
            case ActionListener a -> 1;
            default -> 0;
        };
    }

    static void query(int n) throws SQLException {
        check(n);
    }

    static int catching(int n) {
        try {
            query(n);
            return 0;
        } catch (SQLException e) {
            return 1;
        }
    }

    static String take(ActionListener a) {
        return "taken";
    }

    @SuppressWarnings("unchecked")
    static String lambda(Object o) {
        Function<ActionListener, String> take = Calls::take;
        return ((Function<Object, String>) (Function<?, String>) take).apply(o);
    }

    static boolean goneTypeTest(Object o) {
        return o instanceof Gone;
    }

    static boolean goneArrayTest(Object o) {
        return o instanceof Gone[];
    }

    static Object goneCast(Object o) {
        return (Gone) o;
    }

    static int goneSwitchLabel(Object o) {
        return switch (o) {
            case Gone g -> 1;
            default -> 0;
        };
    }

    // A comparison of an object's class with a class literal reads no `Class` object.
    static boolean classTest(Object o) {
        return o.getClass() == ActionListener.class;
    }

    static boolean goneClassTest(Object o) {
        return o.getClass() == Gone.class;
    }

    static boolean goneClassFirst(Object o) {
        return Gone.class != o.getClass();
    }

    static boolean goneArrayClassTest(Object o) {
        return o.getClass() == Gone[].class;
    }

    static boolean isExactly(Object o, Class<?> type) {
        return o.getClass() == type;
    }

    static boolean goneClassPassed(Object o) {
        return isExactly(o, Gone.class);
    }

    static void check(int n) {
        if (n > 0) {
            throw new IllegalStateException();
        }
    }

    static boolean neverCalled(Object o) {
        return o instanceof SQLException;
    }
}

class Gone {}

class GoneError extends RuntimeException {}
