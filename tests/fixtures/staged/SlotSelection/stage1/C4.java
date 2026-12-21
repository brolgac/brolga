// A library superclass, and a package-private m that an interface call on C4 selects.
class C4 extends java.util.ArrayList<Object> implements I4 {
    int m() {
        return 1;
    }
}
