package pp.a;

public class SuperParent {
    int bar(int x) {
        return x + 1;
    }

    String fun() {
        return "SuperParent.fun";
    }

    public String describe() {
        return fun() + " " + bar(10);
    }
}
