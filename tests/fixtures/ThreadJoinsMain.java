/**
 * A child joins main. Main's exception reaches the default handler while main is still alive;
 * then main ends, and the child sees it ended. The status is 1.
 */
public class ThreadJoinsMain {
    public static void main(String[] args) {
        Thread main = Thread.currentThread();
        Thread child = new Thread(() -> {
            try {
                main.join();
                System.out.println("child saw main end: alive " + main.isAlive() + ", "
                        + main.getState());
            } catch (InterruptedException e) {
                System.out.println("interrupted");
            }
        });
        child.start();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> System.out.println("handler: "
                + t.getName() + " " + e.getMessage() + ", alive " + t.isAlive()));
        System.out.println("main throws");
        throw new IllegalStateException("from main");
    }
}
