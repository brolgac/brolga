// The test removes the class files whose names start with `Gone`. The JVM cannot load a class
// with a supertype that is missing, so each use of one is a finding.
import java.util.function.Supplier;

public class MissingSupertypes {
    public static void main(String[] args) {
        System.out.println(Calls.typeTest(null));
        System.out.println(Calls.cast(null));
        System.out.println(Calls.arrayTest(null));
        System.out.println(Calls.arrayCast(null));
        System.out.println(Calls.allocate());
        System.out.println(Calls.array());
        System.out.println(Calls.arrayOfArrays());
        System.out.println(Calls.literal());
        Calls.staticCall();
        System.out.println(Calls.staticRead());
        Calls.staticWrite();
        System.out.println(Calls.fieldRead(null));
        Calls.fieldWrite(null);
        Calls.virtualCall(null);
        Calls.interfaceCall(null);
        System.out.println(Calls.grandchild(null));
        System.out.println(Calls.implementer(null));
        System.out.println(Calls.subinterface(null));
        System.out.println(Calls.lambda());
        System.out.println(Calls.reference());
        System.out.println(Calls.switchLabel(null));
        System.out.println(Calls.jdkSuperclass(null));
        System.out.println(Calls.missingTarget());
        System.out.println(CatchSite.catching());
    }
}

// Verification resolves the catch type before any method of this class runs.
class CatchSite {
    static String catching() {
        try {
            return "body";
        } catch (OrphanFailure e) {
            return "caught";
        }
    }
}

class Calls {
    static boolean typeTest(Object o) {
        return o instanceof Orphan;
    }

    static Object cast(Object o) {
        return (Orphan) o;
    }

    static boolean arrayTest(Object o) {
        return o instanceof Orphan[];
    }

    static Object arrayCast(Object o) {
        return (Orphan[][]) o;
    }

    static Object allocate() {
        return new Orphan();
    }

    static Object array() {
        return new Orphan[1];
    }

    static Object arrayOfArrays() {
        return new Orphan[1][1];
    }

    static Object literal() {
        return Orphan.class;
    }

    static void staticCall() {
        Orphan.run();
    }

    static int staticRead() {
        return Orphan.count;
    }

    static void staticWrite() {
        Orphan.count = 1;
    }

    static int fieldRead(Orphan o) {
        return o.size;
    }

    static void fieldWrite(Orphan o) {
        o.size = 1;
    }

    static void virtualCall(Orphan o) {
        o.move();
    }

    static void interfaceCall(Narrow n) {
        n.narrow();
    }

    static boolean grandchild(Object o) {
        return o instanceof Grandchild;
    }

    static boolean implementer(Object o) {
        return o instanceof Implementer;
    }

    static boolean subinterface(Object o) {
        return o instanceof Narrow;
    }

    static Object lambda() {
        Narrow n = () -> {};
        return n;
    }

    static Object reference() {
        Supplier<Object> s = Orphan::new;
        return s;
    }

    static int switchLabel(Object o) {
        return switch (o) {
            case null -> 0;
            case Orphan x -> 1;
            default -> 2;
        };
    }

    static boolean jdkSuperclass(Object o) {
        return o instanceof Listener;
    }

    // The lambda's own class has the missing interface.
    static Object missingTarget() {
        GoneTask task = () -> {};
        return task;
    }
}

class Gone {}

interface GoneMarker {}

interface GoneTask {
    void perform();
}

class GoneFailure extends RuntimeException {}

class Orphan extends Gone {
    static int count;
    int size;

    static void run() {}

    void move() {}
}

class Grandchild extends Orphan {}

class Implementer implements GoneMarker {}

interface Narrow extends GoneMarker {
    void narrow();
}

class OrphanFailure extends GoneFailure {}

// This class library has no `java.awt`, so the superclass is missing here though the JDK has it.
class Listener extends java.awt.event.MouseAdapter {}
