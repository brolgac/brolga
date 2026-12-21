import java.io.OutputStream;
import java.io.PrintStream;
import java.util.Hashtable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Library classes that lock or check for other threads, in a program that starts no thread. The
 * arguments are the mode, {@code buffer}, {@code print}, {@code stdout}, {@code map},
 * {@code table} or {@code lock}, and the number of iterations. It prints a checksum, after the
 * numbers {@code stdout} prints to {@code System.out}. {@code BenchLibraryThreads} runs the same
 * loops inside a started thread, in a program whose threads take turns.
 */
public class BenchLibrary {
    /** Counts the bytes written and keeps none. */
    static final class Count extends OutputStream {
        long bytes;

        @Override
        public void write(int b) {
            bytes++;
        }

        @Override
        public void write(byte[] b, int off, int len) {
            bytes += len;
        }
    }

    static long buffer(int n) {
        StringBuffer sb = new StringBuffer();
        long sum = 0;
        for (int i = 0; i < n; i++) {
            sb.append(i % 10).append('x');
            if (sb.length() > 1000) {
                sum += sb.charAt(i % 1000);
                sb.setLength(0);
            }
        }
        return sum + sb.length();
    }

    static long print(int n) {
        Count count = new Count();
        PrintStream out = new PrintStream(count);
        for (int i = 0; i < n; i++) {
            out.println(i);
        }
        out.flush();
        return count.bytes;
    }

    static long stdout(int n) {
        for (int i = 0; i < n; i++) {
            System.out.println(i);
        }
        return n;
    }

    static long map(int n) {
        ConcurrentHashMap<Integer, Integer> map = new ConcurrentHashMap<>();
        long sum = 0;
        for (int i = 0; i < n; i++) {
            map.put(i & 1023, i);
            Integer v = map.get((i * 7) & 1023);
            sum += v == null ? 0 : v & 1;
        }
        return sum + map.size();
    }

    static long table(int n) {
        Hashtable<Integer, Integer> table = new Hashtable<>();
        long sum = 0;
        for (int i = 0; i < n; i++) {
            table.put(i & 1023, i);
            Integer v = table.get((i * 7) & 1023);
            sum += v == null ? 0 : v & 1;
        }
        return sum + table.size();
    }

    static long lock(int n) {
        ReentrantLock lock = new ReentrantLock();
        long sum = 0;
        for (int i = 0; i < n; i++) {
            lock.lock();
            try {
                sum += i;
            } finally {
                lock.unlock();
            }
        }
        return sum;
    }

    static long run(String mode, int n) {
        return switch (mode) {
            case "buffer" -> buffer(n);
            case "print" -> print(n);
            case "map" -> map(n);
            case "table" -> table(n);
            case "lock" -> lock(n);
            case "stdout" -> stdout(n);
            default -> throw new IllegalArgumentException(mode);
        };
    }

    public static void main(String[] args) {
        System.out.println(run(args[0], Integer.parseInt(args[1])));
    }
}
