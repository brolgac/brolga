// Every gap in this program sits in code that cannot execute, so it compiles and runs.

class NeverInitialized {
    // `System.mapLibraryName` is unsupported. The JVM never initializes this class, so this
    // initializer never runs and is never compiled.
    static final long STARTED = System.mapLibraryName("HOME").length();

    static long elapsed() {
        return System.mapLibraryName("HOME").length() - STARTED;
    }
}

abstract class Clock {
    abstract long now();

    long twice() {
        return now() * 2;
    }
}

class FixedClock extends Clock {
    long now() {
        return 21;
    }
}

// Never instantiated, so its override cannot be selected by any dispatch.
class SystemClock extends Clock {
    long now() {
        return System.mapLibraryName("HOME").length();
    }
}

public class UnreachableGaps {
    static long clock() {
        return System.mapLibraryName("HOME").length();
    }

    // Lifting stops at a guarded switch over an enum the library does not have.
    static int describe(java.awt.Window.Type type) {
        return switch (type) {
            case NORMAL -> 1;
            case java.awt.Window.Type t when t.ordinal() > 1 -> 2;
            default -> 3;
        };
    }

    static int used(int x) {
        return x * 7;
    }

    public static void main(String[] args) {
        Clock c = new FixedClock();
        System.out.println("used " + used(6));
        System.out.println("twice " + c.twice());
    }
}
