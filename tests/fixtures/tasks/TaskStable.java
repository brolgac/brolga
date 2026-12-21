/**
 * Every store to {@code count} is to {@code this} in a constructor, so a program with one
 * thread may keep a load of it across a call. Here the constructor publishes {@code this} and
 * yields inside its loop, so a reader on another task sees the field change across its own
 * yield and across entering a monitor.
 */
public class TaskStable {
    static TaskStable shared;
    static final Object lock = new Object();
    int count;

    TaskStable(int rounds) {
        for (int i = 0; i < rounds; i++) {
            count = count + 1;
            shared = this;
            Tasks.yieldNow();
        }
    }

    static int acrossYield(TaskStable s) {
        int before = s.count;
        Tasks.yieldNow();
        return before * 10 + s.count;
    }

    static int acrossMonitor(TaskStable s) {
        int before = s.count;
        synchronized (lock) {
            return before * 10 + s.count;
        }
    }

    public static void main(String[] args) {
        Tasks.start(() -> new TaskStable(4));
        Tasks.yieldNow();
        System.out.println("across a yield " + acrossYield(shared));
        Tasks.start(() -> {
            synchronized (lock) {
                Tasks.yieldNow();
                Tasks.yieldNow();
            }
        });
        Tasks.yieldNow();
        System.out.println("across a monitor " + acrossMonitor(shared));
        while (Tasks.live() > 0) {
            Tasks.yieldNow();
        }
        System.out.println("final " + shared.count);
    }
}
