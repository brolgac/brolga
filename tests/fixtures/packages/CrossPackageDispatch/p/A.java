package p;
public class A {
    String m() { return "A.m"; }
    public String call() { return m(); }
    public static String via(A a) { return a.m(); }
}
