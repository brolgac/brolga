public class Primes {
    static boolean isPrime(int n) {
        if (n < 2) {
            return false;
        }
        if (n == 2) {
            return true;
        }
        if (n % 2 == 0) {
            return false;
        }
        for (int d = 3; d * d <= n; d += 2) {
            if (n % d == 0) {
                return false;
            }
        }
        return true;
    }

    static int countPrimes(int limit) {
        int count = 0;
        for (int n = 2; n <= limit; n++) {
            if (isPrime(n)) {
                count++;
            }
        }
        return count;
    }

    static int collatzSteps(long n) {
        int steps = 0;
        while (n != 1L) {
            if ((n & 1L) == 0L) {
                n = n >> 1;
            } else {
                n = 3L * n + 1L;
            }
            steps++;
        }
        return steps;
    }

    public static void main(String[] args) {
        System.out.println(countPrimes(5000));
        System.out.println(collatzSteps(27L));
        System.out.println(isPrime(997));
        System.out.println(isPrime(999));
    }
}
