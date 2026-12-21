package p;

// Calls resolved to the package-private A1.m and A2.m, which only this package can make.
public class Calls {
    public static int a1(A1 a) {
        return a.m();
    }

    public static int a2(A2 a) {
        return a.m();
    }
}
