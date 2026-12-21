package pp.b;

/** Declares its own {@code m}: it cannot see {@code A.m}, so it overrides nothing. */
public class B extends pp.a.A {
    String m() {
        return "B.m";
    }

    public String callFromB() {
        return m();
    }
}
