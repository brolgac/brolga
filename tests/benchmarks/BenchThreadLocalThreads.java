import java.util.concurrent.atomic.AtomicLong;

/**
 * {@code ThreadLocal} reads in a program with threads. The arguments are the mode and the number
 * of iterations, and it prints a checksum:
 * - {@code get}: one static thread local, read and written in a loop on one thread;
 * - {@code many}: eight thread locals read in turn on one thread;
 * - {@code two}: one static thread local read by two threads that hand over every 64 reads;
 * - {@code workers}: one static thread local read by eight threads that hand over every 64 reads;
 * - {@code inherited}: one inheritable thread local, read in a loop.
 */
public class BenchThreadLocalThreads {
    static final ThreadLocal<int[]> one = ThreadLocal.withInitial(() -> new int[1]);
    static final InheritableThreadLocal<int[]> inheritable = new InheritableThreadLocal<>() {
        @Override
        protected int[] initialValue() {
            return new int[1];
        }
    };

    public static void main(String[] args) throws Exception {
        String mode = args[0];
        int n = Integer.parseInt(args[1]);
        // Starting a thread makes this a program with threads.
        Thread starter = new Thread(() -> one.get()[0] = 1);
        starter.start();
        starter.join();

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
            case "two" -> sum = handOver(2, n);
            case "workers" -> sum = handOver(8, n);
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

    /** Threads that each read 64 times and then yield, so the others take their turns. */
    private static long handOver(int threads, int n) throws Exception {
        AtomicLong total = new AtomicLong();
        Thread[] all = new Thread[threads];
        for (int t = 0; t < threads; t++) {
            all[t] = new Thread(() -> {
                long sum = 0;
                for (int i = 0; i < n / 64; i++) {
                    for (int j = 0; j < 64; j++) {
                        int[] cell = one.get();
                        cell[0] += j;
                        sum += cell[0];
                    }
                    Thread.yield();
                }
                total.addAndGet(sum);
            });
            all[t].start();
        }
        for (Thread thread : all) {
            thread.join();
        }
        return total.get();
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
