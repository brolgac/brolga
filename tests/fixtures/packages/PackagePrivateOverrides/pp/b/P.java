package pp.b;

/** A public {@code m} that does not override the package-private {@code A.m}. */
public class P extends pp.a.A {
    public String m() {
        return "P.m";
    }
}
