/** Integer division and remainder: every JLS edge for int and long, constant and variable divisors. */
public class IntDivision {
    static int idiv(int a, int b) { return a / b; }
    static int irem(int a, int b) { return a % b; }
    static long ldiv(long a, long b) { return a / b; }
    static long lrem(long a, long b) { return a % b; }

    public static void main(String[] args) {
        // Divisors the compiler cannot see: args is empty.
        int zero = args.length, minusOne = args.length - 1, three = args.length + 3;
        int min = Integer.MIN_VALUE + args.length, max = Integer.MAX_VALUE - args.length;
        long lzero = zero, lminusOne = minusOne, lthree = three;
        long lmin = Long.MIN_VALUE + args.length, lmax = Long.MAX_VALUE - args.length;

        System.out.println("int variable");
        int[] dividends = {0, 1, -1, 7, -7, 6, -6, min, max};
        int[] divisors = {1, -1, 2, -2, 3, -3, 7, min, max, minusOne, three};
        for (int a : dividends) {
            StringBuilder line = new StringBuilder();
            for (int b : divisors) {
                line.append(a / b).append(' ').append(a % b).append(' ')
                    .append(idiv(a, b)).append(' ').append(irem(a, b)).append(" | ");
            }
            System.out.println(line);
        }

        System.out.println("long variable");
        long[] ldividends = {0, 1, -1, 7, -7, lmin, lmax, min, max};
        long[] ldivisors = {1, -1, 2, -3, 7, lmin, lmax, lminusOne, lthree, min};
        for (long a : ldividends) {
            StringBuilder line = new StringBuilder();
            for (long b : ldivisors) {
                line.append(a / b).append(' ').append(a % b).append(' ')
                    .append(ldiv(a, b)).append(' ').append(lrem(a, b)).append(" | ");
            }
            System.out.println(line);
        }

        System.out.println("constant divisors");
        System.out.println((min / -1) + " " + (min % -1) + " " + (min / 1) + " " + (min % 1));
        System.out.println((min / 2) + " " + (min % 2) + " " + (min / -2) + " " + (min % -2));
        System.out.println((max / 7) + " " + (max % 7) + " " + (-max / 7) + " " + (-max % -7));
        System.out.println((min / Integer.MIN_VALUE) + " " + (max % Integer.MIN_VALUE));
        System.out.println((lmin / -1L) + " " + (lmin % -1L) + " " + (lmin / 3L) + " " + (lmin % 3L));
        System.out.println((lmax / -7L) + " " + (lmax % -7L) + " " + (lmin / Long.MIN_VALUE));
        System.out.println(idiv(min, -1) + " " + irem(min, -1) + " " + ldiv(lmin, -1) + " " + lrem(lmin, -1));
        int acc = 0;
        for (int i = -50; i < 50; i++) {
            acc += i / 7 + i % 7 + i / -3 + i % -3;
        }
        System.out.println("loop " + acc);

        System.out.println("division by zero");
        try { System.out.println(min / zero); } catch (ArithmeticException e) { System.out.println("int / " + e.getMessage()); }
        try { System.out.println(min % zero); } catch (ArithmeticException e) { System.out.println("int % " + e.getMessage()); }
        try { System.out.println(lmin / lzero); } catch (ArithmeticException e) { System.out.println("long / " + e.getMessage()); }
        try { System.out.println(lmin % lzero); } catch (ArithmeticException e) { System.out.println("long % " + e.getMessage()); }
        try { System.out.println(three / 0); } catch (ArithmeticException e) { System.out.println("int / const " + e.getMessage()); }
        try { System.out.println(three % 0); } catch (ArithmeticException e) { System.out.println("int % const " + e.getMessage()); }
        try { System.out.println(lthree / 0L); } catch (ArithmeticException e) { System.out.println("long / const " + e.getMessage()); }
        try { System.out.println(lthree % 0L); } catch (ArithmeticException e) { System.out.println("long % const " + e.getMessage()); }
        try { System.out.println(idiv(1, zero)); } catch (ArithmeticException e) { System.out.println("idiv " + e.getMessage()); }
        try { System.out.println(lrem(1, lzero)); } catch (ArithmeticException e) { System.out.println("lrem " + e.getMessage()); }
        try {
            int partial = 10;
            partial = partial / three + partial / zero;
            System.out.println("unreached " + partial);
        } catch (ArithmeticException e) {
            System.out.println("mid-expression " + e.getMessage());
        }
        try {
            throwsFromCallee(zero);
        } catch (ArithmeticException e) {
            System.out.println("from callee " + e.getMessage() + " " + (e instanceof RuntimeException));
        }
    }

    static void throwsFromCallee(int z) {
        try {
            System.out.println(1 / z);
        } finally {
            System.out.println("finally ran");
        }
    }
}
