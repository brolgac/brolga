// `Tally.count` is the one implementation of `Counted.count`, and it is small enough to be
// inlined into `through` even though `through` cannot prove its receiver non-null. The receiver
// check stays ahead of the copied body. A `Stray` compiled against the later class no longer
// implements `Counted` and has the same field layout as `Tally`.
public class SkewedInlinedReceiver {
    static Counted pick(int n) {
        if (n == 0) {
            return new Tally();
        }
        if (n == 1) {
            return new Stray();
        }
        return null;
    }

    static int through(Counted c) {
        return c.count() + 1;
    }

    public static void main(String[] args) {
        for (int i = args.length; i < 3; i++) {
            try {
                System.out.println(through(pick(i)));
            } catch (IncompatibleClassChangeError e) {
                System.out.println(e.getStackTrace()[0].getMethodName() + " not a Counted");
            } catch (NullPointerException e) {
                System.out.println(e.getStackTrace()[0].getMethodName() + " null");
            }
        }
        // Uncaught, so the whole trace is compared.
        through(pick(args.length + 1));
    }
}
