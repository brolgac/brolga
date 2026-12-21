package pp.a;

/** Back in package a: overrides {@code A.m}, but not {@code B.m}. */
public class C extends pp.b.B {
    @Override
    String m() {
        return "C.m";
    }
}
