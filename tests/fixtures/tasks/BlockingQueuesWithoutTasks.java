import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.TimeUnit;

/**
 * The blocking queues in a program that starts no thread: adding, taking, draining and timed
 * waits stay in their one-thread form, so it links none of the scheduler. With an argument it
 * waits for good, for the deadlock report: {@code put} on a full array queue, {@code take} on an
 * empty linked queue, {@code takeLast} on an empty deque, or {@code synchronous} for a put that
 * nothing takes.
 */
public class BlockingQueuesWithoutTasks {
    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            waitForGood(args[0]);
        }
        List<BlockingQueue<String>> queues = List.of(new ArrayBlockingQueue<>(2), new ArrayBlockingQueue<>(2, true),
                new LinkedBlockingQueue<>(2), new LinkedBlockingDeque<>(2));
        for (BlockingQueue<String> q : queues) {
            q.put("a");
            q.add("b");
            boolean full = q.offer("c", 2, TimeUnit.MILLISECONDS);
            String first = q.take();
            List<String> drained = new ArrayList<>();
            q.drainTo(drained);
            System.out.println(full + " " + first + " " + drained + " " + q.poll(2, TimeUnit.MILLISECONDS) + " " + q
                    + " " + q.remainingCapacity());
        }
        SynchronousQueue<String> s = new SynchronousQueue<>();
        System.out.println(s.offer("a") + " " + s.offer("a", 2, TimeUnit.MILLISECONDS) + " " + s.poll() + " "
                + s.poll(2, TimeUnit.MILLISECONDS) + " " + s.drainTo(new ArrayList<>()));
    }

    private static void waitForGood(String what) throws InterruptedException {
        System.out.println("waiting");
        switch (what) {
            case "put" -> {
                ArrayBlockingQueue<String> q = new ArrayBlockingQueue<>(1);
                q.put("a");
                q.put("b");
            }
            case "take" -> new LinkedBlockingQueue<String>().take();
            case "takeLast" -> new LinkedBlockingDeque<String>().takeLast();
            case "synchronous" -> new SynchronousQueue<String>().put("a");
            default -> throw new IllegalArgumentException(what);
        }
    }
}
