// A parameter declared as an interface bounds nothing the verifier checks, so a class file that
// is not javac output can pass an object that does not implement it, and can hold a cast that
// javac would have left out. The test replaces `Bad` with such a class. This stub gives the same
// program when it runs unreplaced, apart from the two misuse calls.
interface Base {
}

interface Derived extends Base {
}

interface Other {
}

class Impl implements Derived {
}

class Both implements Other {
}

class Bad {
    static Object up(Derived d, int depth) {
        return d;
    }

    static boolean isOther(Derived d, int depth) {
        return false;
    }

    static Object run() {
        return "stub";
    }

    static boolean runIsOther() {
        return false;
    }
}

public class InterfaceCastTrust {
    public static void main(String[] args) {
        System.out.println(Bad.up(new Impl(), 2) != null);
        System.out.println(Bad.isOther(new Impl(), 2));
        try {
            System.out.println(Bad.run() != null);
        } catch (ClassCastException e) {
            System.out.println("ClassCastException");
        }
        System.out.println(Bad.runIsOther());
    }
}
