import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.DelayQueue;
import java.util.concurrent.Delayed;
import java.util.concurrent.LinkedTransferQueue;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Calls the queues without a limit in a program with threads. Every callback into this program
 * yields, so the compiler counts each call that can reach one as able to switch.
 */
public class UnboundedQueuesNoSwitch {
    static final class Loud {
        final int n;

        Loud(int n) {
            this.n = n;
        }

        @Override
        public boolean equals(Object o) {
            Thread.yield();
            return o instanceof Loud l && l.n == n;
        }

        @Override
        public int hashCode() {
            Thread.yield();
            return n;
        }

        @Override
        public String toString() {
            Thread.yield();
            return "L" + n;
        }
    }

    static <T> T yielding(T value) {
        Thread.yield();
        return value;
    }

    private record Late(int n) implements Delayed {
        @Override
        public long getDelay(TimeUnit unit) {
            return yielding(0L);
        }

        @Override
        public int compareTo(Delayed other) {
            return Integer.compare(n, yielding((Late) other).n);
        }
    }

    public static void main(String[] args) throws InterruptedException {
        PriorityBlockingQueue<Loud> first = new PriorityBlockingQueue<>(4, (a, b) -> yielding(a.n - b.n));
        Thread adds = new Thread(() -> {
            for (int n = 5; n > 0; n--) {
                first.put(new Loud(n));
            }
        });
        System.out.println(first.poll(1, TimeUnit.NANOSECONDS));
        adds.start();
        adds.join();
        System.out.println(first.take() + " " + first.poll(1, TimeUnit.HOURS) + " " + first.contains(new Loud(4)) + " "
                + first.remove(new Loud(3)) + " " + first.removeIf(l -> yielding(l.n == 5)) + " " + first);
        List<Loud> out = new ArrayList<>();
        System.out.println(first.drainTo(out) + " " + out + " " + first.poll());
        first.addAll(out);
        first.clear();
        System.out.println(first.size());

        DelayQueue<Late> delays = new DelayQueue<>();
        Thread adder = new Thread(() -> {
            for (int n = 4; n > 0; n--) {
                delays.put(new Late(n));
            }
        });
        adder.start();
        adder.join();
        List<Late> due = new ArrayList<>();
        System.out.println(delays.take() + " " + delays.poll(1, TimeUnit.HOURS) + " " + delays.poll() + " "
                + delays.drainTo(due) + " " + due);
        delays.addAll(due);
        delays.clear();
        System.out.println(delays.size());

        LinkedTransferQueue<Loud> handed = new LinkedTransferQueue<>();
        boolean[] taken = new boolean[1];
        Thread sends = new Thread(() -> {
            try {
                handed.transfer(new Loud(1));
                taken[0] = handed.tryTransfer(new Loud(2), 1, TimeUnit.HOURS);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        });
        sends.start();
        System.out.println(handed.take());
        System.out.println(handed.poll(1, TimeUnit.HOURS));
        sends.join();
        System.out.println(taken[0]);
        System.out.println(handed.tryTransfer(new Loud(3)) + " " + handed.hasWaitingConsumer() + " "
                + handed.getWaitingConsumerCount());
    }
}
