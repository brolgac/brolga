// A static field that is never written. A test treats it as a singleton field, as a wrong
// analysis would, and checks that a binary built with proof checks aborts at the read.
public class SingletonFieldTrap {
    static Runnable unset;

    public static void main(String[] args) {
        Runnable r = unset;
        System.out.println(r == null ? "null" : "set");
    }
}
