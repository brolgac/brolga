import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.DelayQueue;
import java.util.concurrent.Delayed;
import java.util.concurrent.LinkedTransferQueue;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * What the library does where it differs from OpenJDK 25 on the queues without a limit: a comparator
 * that throws, changes the queue or lets another thread use it, a collection that refuses an
 * element of a {@code drainTo}, and choices the documentation leaves open. The test holds the
 * expected lines, with the JVM's beside them.
 */
public class UnboundedQueueDifferences {
    /** A comparator that runs an action before a comparison, once. */
    static Runnable action;

    static int compare(Integer a, Integer b) {
        Runnable now = action;
        action = null;
        if (now != null) {
            now.run();
        }
        return Integer.compare(a, b);
    }

    static PriorityBlockingQueue<Integer> queue(int... elements) {
        action = null;
        PriorityBlockingQueue<Integer> q = new PriorityBlockingQueue<>(11, UnboundedQueueDifferences::compare);
        for (int e : elements) {
            q.add(e);
        }
        return q;
    }

    static void refuse() {
        throw new IllegalStateException("no");
    }

    static String outcome(Supplier<Object> call) {
        try {
            return String.valueOf(call.get());
        } catch (RuntimeException e) {
            return "thrown";
        }
    }

    static final class Full extends ArrayList<Object> {
        private final int room;

        Full(int room) {
            this.room = room;
        }

        @Override
        public boolean add(Object e) {
            if (size() == room) {
                refuse();
            }
            return super.add(e);
        }
    }

    record Due(String name, long delay) implements Delayed {
        @Override
        public long getDelay(TimeUnit unit) {
            return unit.convert(delay, TimeUnit.NANOSECONDS);
        }

        @Override
        public int compareTo(Delayed other) {
            return Long.compare(delay, ((Due) other).delay);
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** Runs an action the first time its delay is asked for. */
    static final class Changing implements Delayed {
        private final long delay;
        private Runnable first;

        Changing(long delay, Runnable first) {
            this.delay = delay;
            this.first = first;
        }

        @Override
        public long getDelay(TimeUnit unit) {
            Runnable now = first;
            first = null;
            if (now != null) {
                now.run();
            }
            return unit.convert(delay, TimeUnit.NANOSECONDS);
        }

        @Override
        public int compareTo(Delayed other) {
            return Long.compare(delay, ((Changing) other).delay);
        }

        @Override
        public String toString() {
            return delay == 0 ? "due" : "later";
        }
    }

    static Thread sender(LinkedTransferQueue<Object> q, Object e) {
        return start(() -> {
            try {
                q.transfer(e);
            } catch (InterruptedException thrown) {
                throw new AssertionError(thrown);
            }
        });
    }

    /** Two senders wait again after a later one, and are still let go in the order of the queue. */
    static void givenBack() throws InterruptedException {
        LinkedTransferQueue<Object> q = new LinkedTransferQueue<>();
        Thread one = sender(q, "one");
        Thread two = sender(q, "two");
        List<Object> got = new ArrayList<>();
        Thread taker = new Thread(() -> {
            for (int i = 0; i < 100; i++) {
                Thread.yield();
            }
            got.add(q.poll());
            for (int i = 0; i < 100; i++) {
                Thread.yield();
            }
            got.add(one.isAlive() + " " + two.isAlive());
            got.add(q.poll());
            got.add(q.poll());
        });
        String refused = outcome(() -> q.drainTo(new Full(0)));
        taker.start();
        q.transfer("three");
        one.join();
        two.join();
        taker.join();
        System.out.println("senders whose elements came back: " + refused + " " + got);
    }

    static Thread start(Runnable body) {
        Thread thread = new Thread(body);
        thread.start();
        while (thread.isAlive() && thread.getState() == Thread.State.RUNNABLE) {
            Thread.onSpinWait();
        }
        return thread;
    }

    static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    public static void main(String[] args) throws InterruptedException {
        PriorityBlockingQueue<Integer> q = queue(5, 3, 8, 1);
        action = UnboundedQueueDifferences::refuse;
        System.out.println("poll while the comparator throws: " + outcome(q::poll) + " " + q);
        action = UnboundedQueueDifferences::refuse;
        System.out.println("removeIf while the comparator throws: " + outcome(() -> q.removeIf(e -> e == 3)) + " " + q);

        PriorityBlockingQueue<Integer> loses = queue(5, 3, 8, 1, 9);
        action = UnboundedQueueDifferences::refuse;
        System.out.println("remove while the comparator throws: " + outcome(() -> loses.remove((Object) 1)) + " " + loses);

        PriorityBlockingQueue<Integer> adds = queue(5, 3, 8, 1);
        action = () -> adds.add(0);
        System.out.println("add while the comparator adds: " + outcome(() -> adds.add(2)) + " " + adds);
        PriorityBlockingQueue<Integer> takes = queue(5, 3, 8, 1);
        action = takes::poll;
        System.out.println("poll while the comparator polls: " + outcome(takes::poll) + " " + takes);
        PriorityBlockingQueue<Integer> clears = queue(5, 3, 8, 1);
        action = clears::clear;
        System.out.println("add while the comparator clears: " + outcome(() -> clears.add(2)) + " " + clears);

        PriorityBlockingQueue<Integer> shared = queue(5, 3, 8, 1);
        CountDownLatch done = new CountDownLatch(1);
        action = () -> {
            start(() -> {
                shared.clear();
                done.countDown();
            });
            await(done);
        };
        System.out.println("add while the comparator waits for another thread: " + shared.add(2) + " " + shared);

        LinkedTransferQueue<Object> t = new LinkedTransferQueue<>(List.of(1, 2, 3, 4));
        Full two = new Full(2);
        System.out.println("transfer drainTo a full collection: " + outcome(() -> t.drainTo(two)) + " " + two + " " + t);
        t.clear();
        Thread sender = start(() -> {
            try {
                t.transfer("a");
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        });
        System.out.println("a sender whose element is refused: " + outcome(() -> t.drainTo(new Full(0))) + " " + t);
        for (int i = 0; i < 100; i++) {
            Thread.yield();
        }
        System.out.println("it still waits: " + sender.isAlive() + " " + t.poll());
        sender.join();
        givenBack();
        LinkedTransferQueue<Object> ten = new LinkedTransferQueue<>(List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 9));
        var rest = ten.spliterator();
        System.out.println("transfer split of ten: " + rest.trySplit().estimateSize() + " and " + rest.estimateSize());

        DelayQueue<Due> d = new DelayQueue<>();
        String[] got = new String[1];
        Thread taker = start(() -> {
            try {
                got[0] = String.valueOf(d.take());
            } catch (InterruptedException e) {
                got[0] = "interrupted";
            }
        });
        d.add(new Due("a", 0));
        System.out.println("delay add then poll with a taker waiting: " + d.poll());
        d.add(new Due("b", 0));
        taker.join();
        System.out.println("the taker: " + got[0]);
        DelayQueue<Delayed> changing = new DelayQueue<>();
        changing.add(new Changing(TimeUnit.HOURS.toNanos(1), () -> changing.add(new Changing(0, null))));
        System.out.println("delay take while getDelay adds one that is due: " + changing.take() + " " + changing);
        PriorityBlockingQueue<Integer> p = queue();
        Thread other = start(() -> {
            try {
                got[0] = String.valueOf(p.take());
            } catch (InterruptedException e) {
                got[0] = "interrupted";
            }
        });
        p.add(7);
        p.add(1);
        System.out.println("priority add of two, then poll with a taker waiting: " + p.poll());
        other.join();
        System.out.println("the taker: " + got[0]);
    }
}
