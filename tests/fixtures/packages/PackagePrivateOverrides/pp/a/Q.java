package pp.a;

/** Overrides both {@code A.m}, from its own package, and the public {@code P.m}. */
public class Q extends pp.b.P {
    @Override
    public String m() {
        return "Q.m";
    }
}
