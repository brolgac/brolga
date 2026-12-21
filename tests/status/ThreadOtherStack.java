// The stack trace of another live thread.
public class ThreadOtherStack {
    public static void main(String[] args) throws Exception {
        Object gate = new Object();
        Thread waiter = Thread.ofPlatform().daemon().start(() -> {
            synchronized (gate) {
                try {
                    gate.wait();
                } catch (InterruptedException e) {
                    System.out.println("interrupted");
                }
            }
        });
        while (waiter.getState() != Thread.State.WAITING) {
            Thread.sleep(1);
        }
        System.out.println("frames: " + (waiter.getStackTrace().length > 0));
    }
}
