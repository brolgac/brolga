package pp.b;

/** Overrides {@code B.m} only, so calls from package a still reach {@code C.m}. */
public class D extends pp.a.C {
    @Override
    String m() {
        return "D.m";
    }
}
