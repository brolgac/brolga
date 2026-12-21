package pp.b;

/** Package-private methods of the same names as {@code SuperParent}'s, in another package. */
public class SubParentPackage extends pp.a.SuperParent {
    int bar(int x) {
        return x * 100;
    }

    String fun() {
        return "SubParentPackage.fun";
    }

    public String ownFun() {
        return fun();
    }

    public int ownBar(int x) {
        return bar(x);
    }
}
