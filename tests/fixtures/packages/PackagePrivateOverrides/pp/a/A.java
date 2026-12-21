package pp.a;

public class A {
    String m() {
        return "A.m";
    }

    public String callFromA() {
        return m();
    }
}
