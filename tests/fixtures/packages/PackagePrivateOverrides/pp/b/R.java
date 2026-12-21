package pp.b;

/** Implements an interface method with the name of {@code A.m}, which it does not override. */
public class R extends pp.a.A implements Named {
    @Override
    public String m() {
        return "R.m";
    }
}
