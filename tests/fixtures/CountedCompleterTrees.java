import java.util.Random;
import java.util.concurrent.CountedCompleter;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Random trees of completers in pools of one to four threads, and random calls on a chain of three. */
public class CountedCompleterTrees {
    enum Ending { TRY_COMPLETE, PROPAGATE, WALK, LEAVES_FAIL }

    record Counts(AtomicInteger computed, AtomicInteger completed, AtomicInteger sum) {}

    static final class Node extends CountedCompleter<Integer> {
        final Node[] children;
        final int number;
        final Ending ending;
        final Counts counts;

        Node(Node parent, Random random, int depth, Counts counts, Ending ending) {
            super(parent);
            this.counts = counts;
            this.ending = ending;
            number = random.nextInt(100);
            children = new Node[depth == 0 ? 0 : random.nextInt(4)];
            for (int i = 0; i < children.length; i++) {
                children[i] = new Node(this, random, depth - 1, counts, ending);
            }
        }

        @Override
        public void compute() {
            counts.computed.incrementAndGet();
            counts.sum.addAndGet(number);
            setPendingCount(children.length);
            for (Node child : children) child.fork();
            switch (ending) {
                case TRY_COMPLETE -> tryComplete();
                case PROPAGATE -> propagateCompletion();
                case WALK -> {
                    for (CountedCompleter<?> c = firstComplete(); c != null; c = c.nextComplete()) {}
                }
                case LEAVES_FAIL -> {
                    if (children.length == 0 && number % 7 == 0) {
                        throw new IllegalArgumentException("leaf");
                    }
                    tryComplete();
                }
            }
        }

        @Override
        public void onCompletion(CountedCompleter<?> caller) {
            counts.completed.incrementAndGet();
        }

        @Override
        public Integer getRawResult() {
            return counts.sum.get();
        }
    }

    static final class Link extends CountedCompleter<Integer> {
        int result;
        int completed;
        boolean passesFailures = true;

        Link(Link parent, int pending) {
            super(parent, pending);
        }

        @Override
        public void compute() {}

        @Override
        public Integer getRawResult() {
            return result;
        }

        @Override
        protected void setRawResult(Integer value) {
            result = value == null ? -1 : value;
        }

        @Override
        public void onCompletion(CountedCompleter<?> caller) {
            completed++;
        }

        @Override
        public boolean onExceptionalCompletion(Throwable failure, CountedCompleter<?> caller) {
            return passesFailures;
        }
    }

    static void trees() throws InterruptedException {
        for (int threads = 1; threads <= 4; threads++) {
            for (int seed = 0; seed < 80; seed++) {
                var counts = new Counts(new AtomicInteger(), new AtomicInteger(), new AtomicInteger());
                Ending ending = Ending.values()[seed % 4];
                // A pool of its own for each tree: a tree that failed goes on after invoke.
                try (var pool = new ForkJoinPool(threads)) {
                    var root = new Node(null, new Random(seed), 4, counts, ending);
                    try {
                        pool.invoke(root);
                    } catch (IllegalArgumentException expected) {
                        // The state is printed below.
                    }
                    pool.shutdown();
                    if (!pool.awaitTermination(60, TimeUnit.SECONDS)) {
                        throw new AssertionError("the pool did not end");
                    }
                    System.out.println(threads + " " + seed + ": " + counts.sum + " " + counts.computed + " "
                            + (ending == Ending.LEAVES_FAIL ? root.state() : counts.completed));
                }
            }
        }
    }

    static void calls() {
        var random = new Random(98271);
        for (int trial = 0; trial < 500; trial++) {
            var root = new Link(null, random.nextInt(4));
            var middle = new Link(root, random.nextInt(4));
            var leaf = new Link(middle, random.nextInt(4));
            Link[] all = {root, middle, leaf};
            for (int step = 0; step < 20; step++) {
                Link link = all[random.nextInt(3)];
                switch (random.nextInt(10)) {
                    case 0 -> link.tryComplete();
                    case 1 -> link.propagateCompletion();
                    case 2 -> link.firstComplete();
                    case 3 -> link.nextComplete();
                    case 4 -> link.quietlyCompleteRoot();
                    case 5 -> link.cancel(false);
                    case 6 -> {
                        link.passesFailures = random.nextBoolean();
                        link.completeExceptionally(new IllegalArgumentException("x"));
                    }
                    case 7 -> link.complete(random.nextInt(10));
                    case 8 -> link.addToPendingCount(random.nextInt(3) - 1);
                    default -> link.helpComplete(random.nextInt(4));
                }
            }
            var line = new StringBuilder().append(trial);
            for (Link link : all) {
                line.append(' ').append(link.getPendingCount()).append(':').append(link.state()).append(':')
                        .append(link.completed).append(':').append(link.result);
            }
            System.out.println(line);
        }
    }

    public static void main(String[] args) throws InterruptedException {
        trees();
        calls();
    }
}
