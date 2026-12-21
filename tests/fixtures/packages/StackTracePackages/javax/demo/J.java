package javax.demo;

/** A program class in a package the JDK also uses. */
public class J {
    public static void fail() {
        throw new IllegalStateException("from javax.demo.J");
    }

    public static void call(Runnable r) {
        r.run();
    }
}
