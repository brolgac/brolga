// A functional interface with a default method and a static field whose initializer prints.
// Initializing a class that implements it initializes the interface first (JLS 12.4.2), so the
// print shows when each lambda class is initialized.
public class LambdaInterfaceInit {
    static String log(String s) {
        System.out.println("  init " + s);
        return s;
    }

    interface Shout {
        String TAG = log("Shout");
        int apply(int x);
        default int twice(int x) { return apply(apply(x)); }
    }

    interface Quiet {
        String TAG = log("Quiet");
        int apply(int x);
        default int twice(int x) { return apply(apply(x)); }
    }

    interface Never {
        String TAG = log("Never");
        int apply(int x);
        default int twice(int x) { return apply(apply(x)); }
    }

    static Shout plain() { return x -> x + 1; }
    static Quiet capturing(int k) { return x -> x + k; }
    static Never unused() { return x -> x * 3; }

    public static void main(String[] args) {
        System.out.println("start");
        if (args.length > 99) {
            unused();
        }
        System.out.println("before first non-capturing");
        Shout a = plain();
        System.out.println("after first non-capturing");
        Shout b = plain();
        System.out.println("after second non-capturing: same=" + (a == b) + " twice=" + a.twice(1));
        System.out.println("before first capturing");
        Quiet c = capturing(5);
        System.out.println("after first capturing");
        Quiet d = capturing(5);
        System.out.println("after second capturing: same=" + (c == d) + " twice=" + c.twice(1));
        System.out.println("tags " + Shout.TAG + " " + Quiet.TAG);
        System.out.println("end");
    }
}
