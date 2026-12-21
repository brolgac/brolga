// Compiled with --release 8. The private call on `m` needs its null check. A test marks the
// check as proven, as a wrong optimizer would, so a null receiver must abort and name the check
// instead of running the method.
public class InvokeSpecialNullTrap {
    private int k(int x) {
        return x + 1;
    }

    public static void main(String[] args) {
        InvokeSpecialNullTrap m = args.length == 0 ? new InvokeSpecialNullTrap() : null;
        System.out.println(m.k(1));
    }
}
