/** A hook starts a thread during the shutdown and yields until it ends. */
public class TaskHookLive {
    public static void main(String[] args) {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("before " + Tasks.live());
            Tasks.start(() -> System.out.println("child"));
            long deadline = System.nanoTime() + 2_000_000_000L;
            while (Tasks.live() > 0 && System.nanoTime() < deadline) {
                Tasks.yieldNow();
            }
            System.out.println("after " + Tasks.live());
        }));
    }
}
