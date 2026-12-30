import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.DelayQueue;
import java.util.concurrent.Delayed;
import java.util.concurrent.LinkedTransferQueue;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * The queues without a limit in a program that starts no thread: their waits stay in their
 * one-thread form, so it links none of the scheduler. With an argument it waits for good, for the
 * deadlock report.
 */
public class UnboundedQueuesWithoutTasks {
    record Due(long at) implements Delayed {
        @Override
        public long getDelay(TimeUnit unit) {
            return unit.convert(at - System.nanoTime(), TimeUnit.NANOSECONDS);
        }

        @Override
        public int compareTo(Delayed other) {
            return Long.signum(at - ((Due) other).at);
        }

        @Override
        public String toString() {
            return "due";
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            waitForGood(args[0]);
        }
        for (BlockingQueue<String> q : List.of(new PriorityBlockingQueue<String>(), new LinkedTransferQueue<String>())) {
            q.put("b");
            q.add("a");
            String first = q.take();
            List<String> drained = new ArrayList<>();
            q.drainTo(drained);
            System.out.println(first + " " + drained + " " + q.poll(2, TimeUnit.MILLISECONDS) + " " + q);
        }
        LinkedTransferQueue<String> t = new LinkedTransferQueue<>();
        System.out.println(t.tryTransfer("a") + " " + t.tryTransfer("a", 2, TimeUnit.MILLISECONDS) + " " + t);
        DelayQueue<Due> d = new DelayQueue<>();
        long at = System.nanoTime() + 200_000_000;
        d.add(new Due(at));
        System.out.println(d.poll() + " " + d.poll(1, TimeUnit.MILLISECONDS) + " " + d.take() + " "
                + (System.nanoTime() - at >= 0) + " " + d.poll(2, TimeUnit.MILLISECONDS));
    }

    private static void waitForGood(String what) throws InterruptedException {
        System.out.println("waiting");
        switch (what) {
            case "priority" -> new PriorityBlockingQueue<String>().take();
            case "delay" -> new DelayQueue<Due>().take();
            case "take" -> new LinkedTransferQueue<String>().take();
            case "transfer" -> new LinkedTransferQueue<String>().transfer("a");
            default -> throw new IllegalArgumentException(what);
        }
    }
}
