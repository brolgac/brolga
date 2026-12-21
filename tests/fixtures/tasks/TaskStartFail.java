/**
 * Starts tasks until the system refuses one a stack, under an address space limit the test sets.
 * The refused start throws and publishes nothing, every task that did start runs to its end, and
 * a start after they end succeeds.
 */
public class TaskStartFail {
    static boolean stop;
    static int ran;

    public static void main(String[] args) {
        int started = 0;
        String refused = "none";
        while (started < 100_000) {
            try {
                Tasks.start(TaskStartFail::spin);
            } catch (OutOfMemoryError e) {
                refused = e.getMessage();
                break;
            }
            started++;
        }
        System.out.println("refused: " + refused);
        System.out.println("live is started: " + (Tasks.live() == started));
        stop = true;
        while (Tasks.live() > 0) {
            Tasks.yieldNow();
        }
        System.out.println("all ran: " + (ran == started));
        Tasks.start(() -> System.out.println("a start after the refusal runs"));
        while (Tasks.live() > 0) {
            Tasks.yieldNow();
        }
    }

    static void spin() {
        while (!stop) {
            Tasks.yieldNow();
        }
        ran++;
    }
}
