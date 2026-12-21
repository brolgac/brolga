import java.util.Arrays;
import brolga.internal.TestHooks;

/**
 * Objects that only a suspended task holds survive collections: an array in the locals of a
 * task waiting in the ready queue, and an array whose last use is the argument of a runtime
 * call that switches. Another task collects and refills the heap while each is suspended, so a
 * lost array's memory is reused and the check reads the other task's values.
 */
public class TaskRoots {
    static final StringBuilder log = new StringBuilder();

    public static void main(String[] args) {
        Tasks.start(TaskRoots::holder);
        Tasks.start(TaskRoots::collector);
        Tasks.start(() -> log.append("fill=").append(TestHooks.yieldThenFill(new int[64], 7)).append(' '));
        while (Tasks.live() > 0) {
            Tasks.yieldNow();
        }
        System.out.println(log);
    }

    static void holder() {
        int[] mine = new int[64];
        Arrays.fill(mine, 5);
        Tasks.yieldNow();
        Tasks.yieldNow();
        log.append("holder=").append(sum(mine)).append(' ');
    }

    static void collector() {
        System.gc();
        int[][] first = fresh();
        Tasks.yieldNow();
        System.gc();
        int[][] second = fresh();
        Tasks.yieldNow();
        Tasks.yieldNow();
        log.append("collector=").append(intact(first) && intact(second)).append(' ');
    }

    static int[][] fresh() {
        int[][] arrays = new int[200][];
        for (int i = 0; i < arrays.length; i++) {
            arrays[i] = new int[64];
            Arrays.fill(arrays[i], 9);
        }
        return arrays;
    }

    static boolean intact(int[][] arrays) {
        for (int[] a : arrays) {
            if (sum(a) != 64 * 9) {
                return false;
            }
        }
        return true;
    }

    static int sum(int[] a) {
        int s = 0;
        for (int v : a) {
            s += v;
        }
        return s;
    }
}
