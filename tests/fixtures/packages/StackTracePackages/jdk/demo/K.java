package jdk.demo;

/** A program class in a package the JDK also uses. */
public class K {
    public static void fail() {
        throw new IllegalStateException("from jdk.demo.K");
    }

    public static void call(Runnable r) {
        r.run();
    }
}
