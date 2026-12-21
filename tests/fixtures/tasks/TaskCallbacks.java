import java.util.Arrays;

/**
 * Java methods the runtime calls back yield while the runtime holds the caller's objects:
 * {@code toString} under {@code String.valueOf}, {@code hashCode} under {@code Object.toString},
 * and {@code getLocalizedMessage} under {@code Throwable.toString}. Another task collects and
 * refills the heap at each yield, so an object the runtime failed to root is reused.
 */
public class TaskCallbacks {
    static volatile boolean done;

    static int[] payload(int value) {
        int[] a = new int[128];
        Arrays.fill(a, value);
        return a;
    }

    static int sum(int[] a) {
        int s = 0;
        for (int v : a) {
            s += v;
        }
        return s;
    }

    static class Named {
        final int[] data = payload(2);

        @Override
        public String toString() {
            Tasks.yieldNow();
            return "named " + sum(data);
        }
    }

    static class Hashed {
        final int[] data = payload(3);

        @Override
        public int hashCode() {
            Tasks.yieldNow();
            return sum(data);
        }
    }

    static class Failure extends RuntimeException {
        final int[] data = payload(5);

        Failure() {
            super("failure");
        }

        @Override
        public String getLocalizedMessage() {
            Tasks.yieldNow();
            return getMessage() + " " + sum(data);
        }
    }

    static void collector() {
        while (!done) {
            System.gc();
            int[][] filler = new int[200][];
            for (int i = 0; i < filler.length; i++) {
                filler[i] = payload(9);
            }
            Tasks.yieldNow();
        }
    }

    public static void main(String[] args) {
        Tasks.start(TaskCallbacks::collector);
        System.out.println(String.valueOf(new Named()));
        System.out.println(new Hashed().toString().endsWith("@" + Integer.toHexString(3 * 128)));
        System.out.println(new Failure().toString().replace('$', '.'));
        done = true;
        while (Tasks.live() > 0) {
            Tasks.yieldNow();
        }
    }
}
