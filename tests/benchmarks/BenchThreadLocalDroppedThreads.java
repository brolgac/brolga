/**
 * The same as {@code BenchThreadLocalDropped} in a program that starts a thread, which makes it
 * a program with threads. The arguments are the mode (plain or inheritable) and the count. With
 * a third argument, the thread locals are made on the started thread and not on main.
 */
public class BenchThreadLocalDroppedThreads {
    static long run(String mode, int n) {
        long sum = 0;
        for (int i = 0; i < n; i++) {
            ThreadLocal<byte[]> local = mode.equals("inheritable") ? new InheritableThreadLocal<>() : new ThreadLocal<>();
            byte[] v = new byte[1024];
            v[i & 1023] = 1;
            local.set(v);
            sum += local.get()[i & 1023];
        }
        return sum;
    }

    public static void main(String[] args) throws Exception {
        String mode = args[0];
        int n = Integer.parseInt(args[1]);
        boolean worker = args.length > 2;
        long[] sum = new long[1];
        Thread t = new Thread(() -> {
            if (worker) {
                sum[0] = run(mode, n);
            }
        });
        t.start();
        t.join();
        if (!worker) {
            sum[0] = run(mode, n);
        }
        System.out.println(mode + " " + sum[0]);
    }
}
