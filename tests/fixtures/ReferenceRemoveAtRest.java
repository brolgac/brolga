import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;

/** Waits in {@code remove}, in a program with threads, that only a collection of its own ends. */
public class ReferenceRemoveAtRest {
    static Reference<Object> dropped(ReferenceQueue<Object> queue) {
        return new WeakReference<>(new Object(), queue);
    }

    public static void main(String[] args) throws InterruptedException {
        ReferenceQueue<Object> queue = new ReferenceQueue<>();
        Thread other = new Thread(() -> { });
        other.start();
        other.join();
        Reference<Object> alone = dropped(queue);
        System.out.println("nothing else runs: " + (queue.remove() == alone));

        Object[] held = {new Object()};
        Reference<Object> late = new WeakReference<>(held[0], queue);
        System.gc();
        held[0] = null;
        System.out.println("dropped after the last collection: " + (queue.remove() == late));

        Thread sleeper = new Thread(() -> {
            try {
                Thread.sleep(600_000);
            } catch (InterruptedException e) {
                return;
            }
        });
        sleeper.start();
        Reference<Object> beside = dropped(queue);
        System.out.println("beside a sleeper: " + (queue.remove() == beside));
        sleeper.interrupt();
    }
}
