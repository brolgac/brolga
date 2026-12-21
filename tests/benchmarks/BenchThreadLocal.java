/**
 * {@code ThreadLocal} reads in a program that starts no thread. The arguments are the mode and
 * the number of iterations, and it prints a checksum:
 * - {@code get}: one thread local, read and written in a loop;
 * - {@code many}: eight thread locals read in turn;
 * - {@code inherited}: one inheritable thread local, read in a loop.
 */
public class BenchThreadLocal {
    static final ThreadLocal<int[]> one = ThreadLocal.withInitial(() -> new int[1]);
    static final InheritableThreadLocal<int[]> inheritable = new InheritableThreadLocal<>() {
        @Override
        protected int[] initialValue() {
            return new int[1];
        }
    };

    public static void main(String[] args) {
        String mode = args[0];
        int n = Integer.parseInt(args[1]);
        long sum = 0;
        switch (mode) {
            case "get" -> {
                for (int i = 0; i < n; i++) {
                    int[] cell = one.get();
                    cell[0] += i;
                    sum += cell[0];
                }
            }
            case "many" -> {
                ThreadLocal<Integer>[] locals = makeMany();
                for (int i = 0; i < n; i++) {
                    sum += locals[i & 7].get();
                }
            }
            case "inherited" -> {
                for (int i = 0; i < n; i++) {
                    int[] cell = inheritable.get();
                    cell[0] += i;
                    sum += cell[0];
                }
            }
            default -> throw new IllegalArgumentException(mode);
        }
        System.out.println(mode + " " + sum);
    }

    @SuppressWarnings("unchecked")
    static ThreadLocal<Integer>[] makeMany() {
        ThreadLocal<Integer>[] locals = new ThreadLocal[8];
        for (int i = 0; i < locals.length; i++) {
            int value = i;
            locals[i] = ThreadLocal.withInitial(() -> value);
        }
        return locals;
    }
}
