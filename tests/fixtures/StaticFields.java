public class StaticFields {
    static final int SEED = 7;
    static int counter;
    static long total = 100L;
    static double scale;

    static {
        counter = SEED * 3;
        scale = 2.5;
    }

    static boolean isEven(int n) {
        if (n == 0) return true;
        return isOdd(n - 1);
    }

    static boolean isOdd(int n) {
        if (n == 0) return false;
        return isEven(n - 1);
    }

    static void bump(int delta) {
        counter += delta;
        total += (long) delta * 10L;
    }

    public static void main(String[] args) {
        System.out.println(counter);
        System.out.println(total);
        System.out.println(scale);
        bump(5);
        bump(12);
        System.out.println(counter);
        System.out.println(total);
        System.out.println(isEven(18));
        System.out.println(isEven(19));
    }
}
