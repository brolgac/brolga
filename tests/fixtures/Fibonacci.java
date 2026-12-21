public class Fibonacci {
    static int fibRec(int n) {
        if (n <= 1) {
            return n;
        }
        return fibRec(n - 1) + fibRec(n - 2);
    }

    static long fibIter(int n) {
        long a = 0L;
        long b = 1L;
        for (int i = 0; i < n; i++) {
            long next = a + b;
            a = b;
            b = next;
        }
        return a;
    }

    public static void main(String[] args) {
        System.out.println(fibRec(0));
        System.out.println(fibRec(1));
        System.out.println(fibRec(20));
        System.out.println(fibIter(50));
    }
}
