package sun.demo;

/** A program class in a package the JDK also uses. */
public class S {
    public static void fail() {
        throw new IllegalStateException("from sun.demo.S");
    }

    public static void call(Runnable r) {
        r.run();
    }
}
