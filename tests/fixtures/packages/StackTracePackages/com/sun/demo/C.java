package com.sun.demo;

/** A program class in a package the JDK also uses. */
public class C {
    public static void fail() {
        throw new IllegalStateException("from com.sun.demo.C");
    }

    public static void call(Runnable r) {
        r.run();
    }
}
