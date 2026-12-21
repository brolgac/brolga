// A lambda evaluated while its own interface is being initialized is not null. The interface has
// a default method, so initializing the lambda's class initializes it first, and its
// initializer evaluates the same lambda again (JLS 15.27.4: a normally completed evaluation
// produces an instance).
public class ClassInitLambdaReentry {
    interface F {
        int x = check();
        default void d() {}
        void run();
    }

    static F make() { return () -> {}; }

    static int check() {
        F inner = make();
        System.out.println("  inside initializer: null=" + (inner == null));
        return 1;
    }

    interface G {
        int y = probe();
        default void d() {}
        int apply(int v);
    }

    static G twice() { return v -> 2 * v; }

    static int probe() {
        G inner = twice();
        System.out.println("  inside initializer: apply=" + inner.apply(21));
        return 1;
    }

    public static void main(String[] args) {
        F outer = make();
        System.out.println("outer: null=" + (outer == null));
        F again = make();
        System.out.println("same instance: " + (outer == again));
        G g = twice();
        System.out.println("outer: apply=" + g.apply(4));
        System.out.println("same instance: " + (g == twice()));
    }
}
