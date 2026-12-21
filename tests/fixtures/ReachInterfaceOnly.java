// `Formal.greet` and `Casual.greet` are reached only through itable dispatch from a default
// method, and `Greeter.greetBoth` only through the itable entry each class inherits.

interface Greeter {
    String greet(String name);

    default String greetBoth(String a, String b) {
        return greet(a) + " / " + greet(b);
    }
}

interface Polite extends Greeter {
    default String sign() {
        return "regards";
    }
}

class Formal implements Polite {
    public String greet(String name) {
        return "Good day, " + name;
    }
}

class Casual implements Greeter {
    public String greet(String name) {
        return "Hi " + name;
    }
}

public class ReachInterfaceOnly {
    static Greeter pick(int i) {
        return i % 2 == 0 ? new Formal() : new Casual();
    }

    public static void main(String[] args) {
        for (int i = 0; i < 4; i++) {
            Greeter g = pick(i);
            System.out.println(g.greetBoth("Ada", "Bob"));
            if (g instanceof Polite p) {
                System.out.println(p.sign());
            }
        }
    }
}
