package pp.b;

/** Public methods of the same names as {@code SuperParent}'s, in another package. */
public class SubParentPublic extends pp.a.SuperParent {
    public int bar(int x) {
        return x * 1000;
    }

    public String fun() {
        return "SubParentPublic.fun";
    }
}
