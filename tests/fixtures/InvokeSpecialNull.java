// Compiled with --release 8, where a private method called on another instance is an
// invokespecial. The JVM throws NullPointerException for a null receiver even when the method
// never touches `this`, and for a receiver that only a later branch makes null.
public class InvokeSpecialNull {
    private int f = 5;

    private int k(int x) {
        return x + 1;
    }

    private int g() {
        return f;
    }

    private void nothing() {
    }

    private int twice(InvokeSpecialNull other, int x) {
        return other.k(x) + this.k(x);
    }

    static int viaParameter(InvokeSpecialNull m, int x) {
        return m.k(x);
    }

    static String attempt(InvokeSpecialNull m, int which) {
        try {
            switch (which) {
                case 0:
                    return "k " + m.k(1);
                case 1:
                    return "g " + m.g();
                case 2:
                    m.nothing();
                    return "nothing";
                case 3:
                    return "twice " + new InvokeSpecialNull().twice(m, 3);
                case 4:
                    return "parameter " + viaParameter(m, 9);
                default:
                    return "after the field " + (m.f + m.k(2));
            }
        } catch (NullPointerException e) {
            return "NPE";
        }
    }

    public static void main(String[] args) {
        InvokeSpecialNull present = new InvokeSpecialNull();
        InvokeSpecialNull absent = args.length > 5 ? present : null;
        for (int which = 0; which < 6; which++) {
            System.out.println("present " + attempt(present, which));
            System.out.println("absent " + attempt(absent, which));
        }
        System.out.println("done");
    }
}
