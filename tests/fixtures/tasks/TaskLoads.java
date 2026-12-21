/**
 * Loads of fields another task writes are not reused across a switch: across a yield, a call
 * that yields, loop iterations that yield, a loop whose exit test reads the field, and a
 * contended monitor entry. A reference read before a yield and null after it throws. The writer
 * takes one step at each of main's yields, so every value main reads is fixed.
 */
public class TaskLoads {
    static final Object lock = new Object();
    static TaskLoads s;

    int plain;
    TaskLoads next;

    static void writer() {
        s.plain = 1;
        Tasks.yieldNow();
        s.plain = 2;
        Tasks.yieldNow();
        for (int v = 3; v <= 8; v++) {
            s.plain = v;
            Tasks.yieldNow();
        }
        s.next = null;
        Tasks.yieldNow();
        synchronized (lock) {
            Tasks.yieldNow();
            s.plain = 10;
        }
    }

    static void pause() {
        Tasks.yieldNow();
    }

    static String acrossYield(TaskLoads t) {
        int a = t.plain;
        Tasks.yieldNow();
        return a + " " + t.plain;
    }

    static String acrossCall(TaskLoads t) {
        int a = t.plain;
        pause();
        return a + " " + t.plain;
    }

    static int acrossIterations(TaskLoads t) {
        int sum = 0;
        for (int i = 0; i < 3; i++) {
            sum += t.plain;
            Tasks.yieldNow();
        }
        return sum;
    }

    static int untilChanged(TaskLoads t) {
        int yields = 0;
        while (t.plain < 8) {
            Tasks.yieldNow();
            yields++;
        }
        return yields;
    }

    static String nullAfterYield(TaskLoads t) {
        int first = t.next.plain;
        Tasks.yieldNow();
        try {
            return first + " " + t.next.plain;
        } catch (NullPointerException e) {
            return first + " then null";
        }
    }

    static String acrossMonitor(TaskLoads t) {
        Tasks.yieldNow();
        int a = t.plain;
        synchronized (lock) {
            return a + " " + t.plain;
        }
    }

    public static void main(String[] args) {
        s = new TaskLoads();
        s.next = new TaskLoads();
        Tasks.start(TaskLoads::writer);
        System.out.println("yield " + acrossYield(s));
        System.out.println("call " + acrossCall(s));
        System.out.println("iterations " + acrossIterations(s));
        System.out.println("until changed " + untilChanged(s));
        System.out.println("null " + nullAfterYield(s));
        System.out.println("monitor " + acrossMonitor(s));
        while (Tasks.live() > 0) {
            Tasks.yieldNow();
        }
        System.out.println("final " + s.plain);
    }
}
