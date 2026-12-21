/**
 * Makes and drops thread locals, each with a 1 KB value, on the main thread. The arguments are
 * the mode (plain or inheritable) and the count. The program starts no thread.
 */
public class BenchThreadLocalDropped {
    public static void main(String[] args) {
        String mode = args[0];
        int n = Integer.parseInt(args[1]);
        long sum = 0;
        for (int i = 0; i < n; i++) {
            ThreadLocal<byte[]> local = mode.equals("inheritable") ? new InheritableThreadLocal<>() : new ThreadLocal<>();
            byte[] v = new byte[1024];
            v[i & 1023] = 1;
            local.set(v);
            sum += local.get()[i & 1023];
        }
        System.out.println(mode + " " + sum);
    }
}
