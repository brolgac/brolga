import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.DelayQueue;
import java.util.concurrent.Delayed;
import java.util.concurrent.LinkedTransferQueue;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Threads that wait on a {@code PriorityBlockingQueue}, a {@code DelayQueue} and a
 * {@code LinkedTransferQueue}. Each step waits until the threads before it are parked, so the
 * output does not depend on time.
 */
public class UnboundedQueueThreads {
    /** Ordered by its due time; with a time of the past or the far future its delay is settled. */
    record Due(String name, long at) implements Delayed {
        @Override
        public long getDelay(TimeUnit unit) {
            return unit.convert(at - System.nanoTime(), TimeUnit.NANOSECONDS);
        }

        @Override
        public int compareTo(Delayed other) {
            return Long.compare(at - ((Due) other).at, 0);
        }

        @Override
        public String toString() {
            return name;
        }
    }

    static final long START = System.nanoTime();

    static Due past(int i) {
        return new Due("p" + i, START - 1_000_000 + i);
    }

    static Due far(int i) {
        return new Due("f" + i, START + 3_600_000_000_000L + i);
    }

    interface Body {
        Object run() throws InterruptedException;
    }

    /** A thread that keeps the outcome of one call. */
    static final class Call {
        final Thread thread;
        volatile String result;

        Call(Body body) {
            thread = new Thread(() -> {
                String end;
                try {
                    end = String.valueOf(body.run());
                } catch (InterruptedException e) {
                    end = "InterruptedException";
                }
                result = end + (Thread.currentThread().isInterrupted() ? ", interrupted" : "");
            });
            thread.start();
        }

        Call parked() {
            while (thread.getState() != Thread.State.WAITING && thread.getState() != Thread.State.TIMED_WAITING) {
                if (!thread.isAlive()) {
                    throw new AssertionError("ended: " + result);
                }
                Thread.onSpinWait();
            }
            return this;
        }

        String end() throws InterruptedException {
            thread.join();
            return result;
        }
    }

    static Call sender(LinkedTransferQueue<Object> q, Object e) {
        return new Call(() -> {
            q.transfer(e);
            return "sent " + e;
        }).parked();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static BlockingQueue<Object> make(int kind) {
        return switch (kind) {
            case 0 -> new PriorityBlockingQueue<>();
            case 1 -> (BlockingQueue) new DelayQueue<>();
            default -> new LinkedTransferQueue<>();
        };
    }

    static Object element(int kind, int i) {
        return kind == 1 ? past(i) : (Object) i;
    }

    static void takers(int kind) throws InterruptedException {
        System.out.println("== " + make(kind).getClass().getSimpleName());
        BlockingQueue<Object> q = make(kind);
        Call take = new Call(q::take).parked();
        q.put(element(kind, 1));
        System.out.println("take: " + take.end() + " " + q);
        Call poll = new Call(() -> q.poll(1, TimeUnit.HOURS)).parked();
        q.put(element(kind, 2));
        System.out.println("timed poll: " + poll.end() + " " + q);
        System.out.println("out of time: " + new Call(() -> q.poll(2, TimeUnit.MILLISECONDS)).end());

        Call stopped = new Call(q::take).parked();
        Call behind = new Call(q::take).parked();
        stopped.thread.interrupt();
        System.out.println("interrupted: " + stopped.end());
        q.put(element(kind, 3));
        System.out.println("the one behind: " + behind.end());
        Call gone = new Call(() -> q.poll(300, TimeUnit.MILLISECONDS)).parked();
        Call next = new Call(q::take).parked();
        System.out.println("out of time before another: " + gone.end());
        q.put(element(kind, 4));
        System.out.println("the other: " + next.end());

        List<Call> calls = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            calls.add(new Call(q::take).parked());
        }
        List<Object> given = new ArrayList<>();
        for (int i = 9; i > 4; i--) {
            given.add(element(kind, i));
        }
        q.addAll(given);
        List<String> got = new ArrayList<>();
        for (Call call : calls) {
            got.add(call.end());
        }
        Collections.sort(got);
        System.out.println("five takers: " + got + " " + q);

        Call many = new Call(() -> {
            long sum = 0;
            for (int i = 0; i < 20_000; i++) {
                Object e = q.take();
                sum += e instanceof Due due ? due.at - START + 1_000_000 : (Integer) e;
            }
            return sum;
        });
        for (int i = 1; i <= 20_000; i++) {
            q.put(element(kind, i));
            if (i % 1000 == 0) {
                Thread.yield();
            }
        }
        System.out.println("sum of 20000: " + many.end() + " " + q);
    }

    /** The smallest time limits have passed at once, and the largest does not run out. */
    static void limits(int kind) throws InterruptedException {
        BlockingQueue<Object> q = make(kind);
        for (int filled = 0; filled < 2; filled++) {
            for (long limit : new long[] {0, -1, Long.MIN_VALUE}) {
                System.out.println("limit " + limit + ": " + q.poll(limit, TimeUnit.NANOSECONDS) + " "
                        + q.poll(limit, TimeUnit.DAYS));
            }
            if (kind != 1) {
                break;
            }
            q.put(far(1));
        }
        q.clear();
        Call longest = new Call(() -> q.poll(Long.MAX_VALUE, TimeUnit.NANOSECONDS)).parked();
        q.put(element(kind, 5));
        System.out.println("the longest: " + longest.end());
        longest = new Call(() -> q.poll(Long.MAX_VALUE, TimeUnit.DAYS)).parked();
        q.put(element(kind, 6));
        System.out.println("the longest in days: " + longest.end() + " " + q);
    }

    static void transferLimits() throws InterruptedException {
        LinkedTransferQueue<Object> q = new LinkedTransferQueue<>();
        for (long limit : new long[] {0, -1, Long.MIN_VALUE}) {
            System.out.println("transfer limit " + limit + ": " + q.tryTransfer("a", limit, TimeUnit.NANOSECONDS) + " "
                    + q.tryTransfer("a", limit, TimeUnit.DAYS) + " " + q);
        }
        Call longest = new Call(() -> q.tryTransfer("b", Long.MAX_VALUE, TimeUnit.NANOSECONDS)).parked();
        System.out.println("the longest transfer: " + q.take() + " " + longest.end());
        longest = new Call(() -> q.tryTransfer("c", Long.MAX_VALUE, TimeUnit.DAYS)).parked();
        System.out.println("the longest transfer in days: " + q.take() + " " + longest.end());
    }

    static void delays() throws InterruptedException {
        System.out.println("== delays");
        DelayQueue<Due> q = new DelayQueue<>();
        q.add(far(1));
        Call take = new Call(q::take).parked();
        q.add(far(2));
        q.add(past(1));
        System.out.println("one that is due goes first: " + take.end() + " " + q);
        q.clear();
        Call first = new Call(q::take).parked();
        Call second = new Call(q::take).parked();
        q.add(new Due("soon", System.nanoTime() + 20_000_000));
        q.add(new Due("next", System.nanoTime() + 25_000_000));
        String[] both = {first.end(), second.end()};
        Arrays.sort(both);
        System.out.println("two takers wait for two: " + Arrays.toString(both));
        Call stopped = new Call(q::take).parked();
        Call behind = new Call(q::take).parked();
        q.add(new Due("late", System.nanoTime() + 20_000_000));
        stopped.thread.interrupt();
        System.out.println("the first is interrupted: " + stopped.end() + ", " + behind.end());
        q.add(far(1));
        Call timed = new Call(() -> q.poll(300, TimeUnit.MILLISECONDS)).parked();
        System.out.println("out of time before it is due: " + timed.end() + " " + q);
        Call left = new Call(q::take).parked();
        q.remove(far(1));
        q.add(past(7));
        System.out.println("the head was removed: " + left.end() + " " + q);
    }

    static void transfers() throws InterruptedException {
        System.out.println("== transfers");
        LinkedTransferQueue<Object> q = new LinkedTransferQueue<>();
        Call sent = sender(q, "a");
        System.out.println("while it waits: " + q + " " + q.size() + " " + q.peek() + " " + q.contains("a") + " "
                + q.hasWaitingConsumer());
        System.out.println("poll: " + q.poll() + ", " + sent.end());
        q.add("x");
        sent = sender(q, "b");
        System.out.println("behind another: " + q + " " + q.take() + " " + q.take() + ", " + sent.end());

        Call remove = sender(q, "c");
        System.out.println("remove: " + q.remove("c") + ", " + remove.end());
        Call clear = sender(q, "d");
        q.clear();
        System.out.println("clear: " + clear.end());
        Call removeIf = sender(q, "e");
        System.out.println("removeIf: " + q.removeIf("e"::equals) + ", " + removeIf.end());
        Call one = sender(q, "f");
        Call two = sender(q, "g");
        List<Object> into = new ArrayList<>();
        System.out.println("drainTo: " + q.drainTo(into) + " " + into + ", " + one.end() + ", " + two.end());
        Call[] some = {sender(q, "f"), sender(q, "g"), sender(q, "h"), sender(q, "i"), sender(q, "j")};
        System.out.println("removeAll: " + q.removeAll(List.of("g", "z")) + " " + q + ", " + some[1].end());
        System.out.println("retainAll: " + q.retainAll(List.of("f", "h", "j")) + " " + q + ", " + some[3].end());
        Iterator<Object> walk = q.iterator();
        walk.next();
        walk.next();
        walk.remove();
        System.out.println("an iterator: " + q + ", " + some[2].end());
        q.add("k");
        System.out.println("from the first: " + q.poll() + ", " + some[0].end() + " " + q.poll() + ", " + some[4].end()
                + " " + q.poll());
        Call middle = sender(q, "h");
        Call last = sender(q, "i");
        System.out.println("the second goes first: " + q.remove("i") + ", " + last.end() + " " + q + " " + q.poll() + ", "
                + middle.end());

        Call stopped = sender(q, "j");
        stopped.thread.interrupt();
        System.out.println("interrupted: " + stopped.end() + " " + q);
        Call late = new Call(() -> q.tryTransfer("k", 5, TimeUnit.MILLISECONDS));
        System.out.println("out of time: " + late.end() + " " + q);
        Call timed = new Call(() -> q.tryTransfer("l", 1, TimeUnit.HOURS)).parked();
        System.out.println("in time: " + q.take() + ", " + timed.end());

        Call taker = new Call(q::take).parked();
        Call other = new Call(() -> q.poll(1, TimeUnit.HOURS)).parked();
        System.out.println("takers: " + q.hasWaitingConsumer() + " " + q.getWaitingConsumerCount() + " " + q);
        Call refused = new Call(() -> {
            Thread.currentThread().interrupt();
            q.transfer("m");
            return "sent";
        });
        System.out.println("an interrupted sender: " + refused.end() + " " + q.getWaitingConsumerCount());
        System.out.println("tryTransfer: " + q.tryTransfer("n"));
        q.transfer("o");
        String[] both = {taker.end(), other.end()};
        Arrays.sort(both);
        System.out.println("served: " + Arrays.toString(both) + " " + q.hasWaitingConsumer() + " " + q.tryTransfer("p"));

        Call echo = new Call(() -> {
            for (int i = 0; i < 5000; i++) {
                q.transfer(i);
            }
            return "sent all";
        });
        int wrong = 0;
        for (int i = 0; i < 5000; i++) {
            if (!q.take().equals(i)) {
                wrong++;
            }
        }
        System.out.println("5000 transfers: " + echo.end() + ", wrong " + wrong + " " + q);
    }

    public static void main(String[] args) throws InterruptedException {
        for (int kind = 0; kind < 3; kind++) {
            takers(kind);
            limits(kind);
        }
        transferLimits();
        delays();
        transfers();
    }
}
