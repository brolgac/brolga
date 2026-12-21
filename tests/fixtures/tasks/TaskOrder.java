/**
 * Tasks run in FIFO order, a start does not yield, and a task that overflows its stack catches
 * {@code StackOverflowError} on its own stack. An exception that escapes a task is printed as
 * for an unnamed virtual thread, and the other tasks keep running.
 */
public class TaskOrder {
    static final StringBuilder log = new StringBuilder();
    static int depth;

    public static void main(String[] args) {
        Tasks.start(() -> steps("a", 3));
        Tasks.start(() -> steps("b", 2));
        log.append("m ");
        Tasks.yieldNow();
        log.append("m ");
        Tasks.start(TaskOrder::overflow);
        Tasks.start(TaskOrder::fail);
        Tasks.start(() -> steps("c", 2));
        while (Tasks.live() > 0) {
            Tasks.yieldNow();
        }
        System.out.println(log);
        System.out.println("live " + Tasks.live());
    }

    static void steps(String name, int count) {
        for (int i = 0; i < count; i++) {
            log.append(name).append(i).append(' ');
            Tasks.yieldNow();
        }
    }

    static void overflow() {
        try {
            recurse();
        } catch (StackOverflowError e) {
            log.append("overflow ").append(depth > 1000).append(' ');
        }
    }

    static void recurse() {
        depth++;
        recurse();
    }

    static void fail() {
        throw new IllegalStateException("task failed");
    }
}
