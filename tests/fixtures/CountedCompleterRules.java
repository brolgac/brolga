import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CountedCompleter;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Pending counts, completion and failure one method at a time, on the calling thread; then what
 * crosses threads, and what {@code join} and {@code helpComplete} run in the waiting thread.
 */
public class CountedCompleterRules {
    static <T extends Throwable> void sneak(Throwable t) throws T {
        @SuppressWarnings("unchecked")
        T thrown = (T) t;
        throw thrown;
    }

    /** A JVM throws a copy across threads with the original as its cause. */
    static String describe(Throwable t) {
        if (t == null) {
            return "null";
        }
        while (t.getCause() != null && t.getCause().getClass() == t.getClass()) {
            t = t.getCause();
        }
        return t.getClass().getSimpleName() + "(" + t.getMessage() + ")"
                + (t.getCause() == null ? "" : " cause=" + describe(t.getCause()));
    }

    static class Node extends CountedCompleter<String> {
        final String name;
        Runnable body;
        Runnable hook;
        boolean passOn = true;
        RuntimeException hookThrows;
        RuntimeException completionThrows;
        boolean setThrows;
        String result;

        Node(Node parent, String name) {
            super(parent);
            this.name = name;
        }

        @Override
        public void compute() {
            System.out.println("    compute " + name);
            if (body != null) {
                body.run();
            }
        }

        @Override
        public void onCompletion(CountedCompleter<?> caller) {
            System.out.println("    onCompletion " + name + " from " + ((Node) caller).name
                    + " done=" + isDone() + " pending=" + getPendingCount());
            if (completionThrows != null) {
                throw completionThrows;
            }
        }

        @Override
        public boolean onExceptionalCompletion(Throwable ex, CountedCompleter<?> caller) {
            System.out.println("    onExceptionalCompletion " + name + " from " + ((Node) caller).name
                    + " " + describe(ex) + " abnormal=" + isCompletedAbnormally()
                    + " cancelled=" + isCancelled());
            if (hook != null) {
                hook.run();
            }
            if (hookThrows != null) {
                throw hookThrows;
            }
            return passOn;
        }

        @Override
        public void completeExceptionally(Throwable ex) {
            System.out.println("    completeExceptionally " + name);
            super.completeExceptionally(ex);
        }

        @Override
        public String getRawResult() {
            return result;
        }

        @Override
        protected void setRawResult(String value) {
            System.out.println("    setRawResult " + name + " " + value);
            if (setThrows) {
                throw new IllegalStateException("set");
            }
            result = value;
        }

        boolean runExec() {
            return exec();
        }

        // Neither is a method of the class, so neither is ever called by it.
        void completerStep(Throwable ex) {
            throw new AssertionError(ex);
        }

        String state_() {
            return name + ":" + state() + " pending=" + getPendingCount() + " "
                    + describe(getException());
        }
    }

    static Node r, m, l;

    static void chain() {
        r = new Node(null, "r");
        m = new Node(r, "m");
        l = new Node(m, "l");
    }

    static void states() {
        System.out.println("  " + l.state_() + " | " + m.state_() + " | " + r.state_());
    }

    interface Step {
        void run() throws Exception;
    }

    static void attempt(String label, Step step) {
        System.out.println(label);
        try {
            step.run();
        } catch (Throwable t) {
            System.out.println("  threw " + describe(t));
        }
    }

    static void counts() {
        chain();
        System.out.println("  " + (l.getCompleter() == m) + " " + r.getCompleter() + " "
                + (l.getRoot() == r) + " " + (r.getRoot() == r));
        System.out.println("  " + r.decrementPendingCountUnlessZero() + " " + r.getPendingCount());
        r.setPendingCount(5);
        r.addToPendingCount(-7);
        System.out.println("  " + r.getPendingCount() + " " + r.decrementPendingCountUnlessZero()
                + " " + r.getPendingCount());
        System.out.println("  " + r.compareAndSetPendingCount(0, 9) + " "
                + r.compareAndSetPendingCount(-3, 2) + " " + r.getPendingCount());
        r.tryComplete();
        r.propagateCompletion();
        System.out.println("  " + r.state_());
        r.tryComplete();
        r.tryComplete();
        r.propagateCompletion();
        chain();
        m.setPendingCount(1);
        l.tryComplete();
        states();
        l.tryComplete();
        states();
    }

    static void traversal() {
        chain();
        m.setPendingCount(1);
        l.setPendingCount(1);
        System.out.println("  " + (l.firstComplete() == null) + " " + l.getPendingCount());
        System.out.println("  " + (l.firstComplete() == l));
        System.out.println("  " + (l.nextComplete() == null) + " " + m.getPendingCount());
        System.out.println("  " + (l.nextComplete() == m) + " " + (m.nextComplete() == r));
        System.out.println("  " + (r.nextComplete() == null));
        states();
        chain();
        l.quietlyCompleteRoot();
        states();
    }

    static void failures() {
        attempt("completeExceptionally goes up", () -> {
            chain();
            l.completeExceptionally(new IllegalStateException("x"));
            states();
            l.completeExceptionally(new IllegalStateException("y"));
            states();
        });
        attempt("a checked exception handed over", () -> {
            chain();
            l.completeExceptionally(new Exception("checked"));
            states();
        });
        attempt("a checked exception thrown", () -> {
            chain();
            l.body = () -> CountedCompleterRules.<RuntimeException>sneak(new Exception("checked"));
            l.quietlyInvoke();
            states();
        });
        attempt("a CancellationException thrown", () -> {
            chain();
            l.body = () -> {
                throw new CancellationException("thrown");
            };
            l.quietlyInvoke();
            states();
        });
        attempt("not passed on", () -> {
            chain();
            m.passOn = false;
            l.completeExceptionally(new Error("e"));
            states();
        });
        attempt("a completer already done", () -> {
            chain();
            m.quietlyComplete();
            l.completeExceptionally(new Error("e"));
            states();
        });
        attempt("a task already done", () -> {
            chain();
            l.quietlyComplete();
            l.completeExceptionally(new Error("e"));
            states();
        });
        attempt("cancel calls no hook", () -> {
            chain();
            System.out.println("  " + l.cancel(true));
            l.completeExceptionally(new Error("e"));
            states();
            r.cancel(false);
            r.tryComplete();
            states();
        });
        attempt("compute throws after completing", () -> {
            chain();
            l.body = () -> {
                l.quietlyComplete();
                throw new Error("late");
            };
            l.quietlyInvoke();
            states();
        });
        for (int which = 0; which < 3; which++) {
            int at = which;
            for (String how : new String[] {"completeExceptionally", "quietlyInvoke", "invoke"}) {
                attempt("the hook " + at + " throws, by " + how, () -> {
                    chain();
                    (at == 0 ? r : at == 1 ? m : l).hookThrows = new RuntimeException("hook " + at);
                    l.body = () -> {
                        throw new Error("body");
                    };
                    try {
                        switch (how) {
                            case "completeExceptionally" -> l.completeExceptionally(new Error("e"));
                            case "quietlyInvoke" -> l.quietlyInvoke();
                            default -> l.invoke();
                        }
                    } finally {
                        states();
                    }
                });
            }
        }
        attempt("each is done before its hook runs", () -> {
            chain();
            l.hook = () -> states();
            r.hook = () -> states();
            l.completeExceptionally(new Error("e"));
        });
        attempt("a hook that completes", () -> {
            chain();
            l.hook = () -> {
                l.completeExceptionally(new Error("again"));
                m.quietlyComplete();
            };
            l.completeExceptionally(new Error("e"));
            states();
        });
        attempt("onCompletion throws to the caller of tryComplete", () -> {
            chain();
            r.completionThrows = new RuntimeException("onCompletion");
            try {
                l.tryComplete();
            } finally {
                states();
            }
        });
        attempt("onCompletion throws inside compute", () -> {
            chain();
            r.completionThrows = new RuntimeException("onCompletion");
            l.body = () -> l.tryComplete();
            l.quietlyInvoke();
            states();
        });
        attempt("a long chain", () -> {
            var root = new CountedCompleter<Void>() {
                @Override
                public void compute() {
                }
            };
            CountedCompleter<?> tip = root;
            for (int i = 0; i < 20_000; i++) {
                tip = new Link(tip);
            }
            System.out.println("  " + (tip.getRoot() == root));
            tip.tryComplete();
            System.out.println("  " + root.isCompletedNormally());
            root.reinitialize();
            tip.completeExceptionally(new Error("deep"));
            System.out.println("  " + describe(root.getException()));
        });
    }

    static final class Link extends CountedCompleter<Void> {
        Link(CountedCompleter<?> parent) {
            super(parent);
        }

        @Override
        public void compute() {
        }
    }

    static void completing() {
        attempt("exec", () -> {
            var node = new Node(null, "r");
            node.setPendingCount(1);
            node.body = node::tryComplete;
            for (int i = 0; i < 3; i++) {
                System.out.println("  " + node.runExec() + " " + node.state_());
            }
        });
        attempt("complete", () -> {
            chain();
            m.setPendingCount(1);
            l.setPendingCount(5);
            l.complete("v");
            states();
            l.complete("w");
            states();
            System.out.println("  " + l.join() + " " + l.resultNow());
        });
        attempt("complete a task that was cancelled", () -> {
            chain();
            l.cancel(false);
            l.complete("v");
            states();
        });
        attempt("setRawResult throws", () -> {
            chain();
            l.setThrows = true;
            try {
                l.complete("v");
            } finally {
                states();
            }
        });
        attempt("onCompletion throws in complete", () -> {
            chain();
            l.completionThrows = new RuntimeException("onCompletion");
            try {
                l.complete("v");
            } finally {
                states();
            }
        });
        attempt("reinitialize keeps the count", () -> {
            var node = new Node(null, "r");
            node.setPendingCount(3);
            node.completeExceptionally(new Error("e"));
            node.reinitialize();
            System.out.println("  " + node.state_());
        });
        attempt("invoke a task that is done", () -> {
            var node = new Node(null, "r");
            node.quietlyComplete();
            System.out.println("  " + node.invoke());
        });
    }

    /** A leaf of a tree that reports on the thread that runs it, when asked to. */
    static final class Step_ extends CountedCompleter<Void> {
        final String name;
        final List<String> ran;
        Runnable body;

        Step_(Step_ parent, String name, List<String> ran) {
            super(parent);
            this.name = name;
            this.ran = ran;
        }

        @Override
        public void compute() {
            ran.add(name);
            if (body != null) {
                body.run();
            }
            tryComplete();
        }
    }

    /** A root of three leaves, which needs its three completions and no {@code compute}. */
    static Step_ three(List<String> ran) {
        var root = new Step_(null, "root", ran);
        root.setPendingCount(2);
        for (int i = 0; i < 3; i++) {
            new Step_(root, "s" + i, ran).fork();
        }
        return root;
    }

    static void inWorker(String label, boolean async, Runnable step) throws Exception {
        System.out.println(label + (async ? ", async" : ""));
        try (var pool = new ForkJoinPool(1, ForkJoinPool.defaultForkJoinWorkerThreadFactory, null,
                async)) {
            pool.submit(() -> {
                step.run();
                ForkJoinTask.helpQuiesce();
            }).get();
        }
    }

    static void helping() throws Exception {
        for (boolean async : new boolean[] {false, true}) {
            for (int max : new int[] {-1, 0, 1, 2, 10}) {
                inWorker("helpComplete " + max, async, () -> {
                    var ran = new ArrayList<String>();
                    var root = three(ran);
                    root.helpComplete(max);
                    System.out.println("  ran " + ran.size() + (max < 3 && !async ? " " + ran : "")
                            + " pending=" + root.getPendingCount() + " done=" + root.isDone());
                });
            }
            inWorker("unrelated work queued first", async, () -> {
                var ran = new ArrayList<String>();
                new Step_(null, "other", ran).fork();
                var root = three(ran);
                root.helpComplete(10);
                System.out.println("  " + ran + " " + root.isDone());
            });
            inWorker("join takes its own from under other work", async, () -> {
                var ran = new ArrayList<String>();
                var root = new Step_(null, "root", ran);
                root.setPendingCount(1);
                new Step_(root, "s0", ran).fork();
                new Step_(null, "other", ran).fork();
                new Step_(root, "s1", ran).fork();
                root.join();
                System.out.println("  " + ran);
            });
        }
        inWorker("join under other work, its subtasks forking as they run", false, () -> {
            var ran = new ArrayList<String>();
            var root = new Step_(null, "root", ran);
            root.setPendingCount(2);
            for (int i = 0; i < 3; i++) {
                var child = new Step_(root, "s" + i, ran);
                child.body = () -> {
                    child.addToPendingCount(1);
                    new Step_(child, child.name + "'s", ran).fork();
                };
                child.fork();
                new Step_(null, "other", ran).fork();
            }
            root.join();
            System.out.println("  " + ran.stream().filter(n -> !n.equals("other")).sorted().toList()
                    + " " + root.isDone());
        });
        inWorker("a nested helper consumes an entry in the outer batch", false, () -> {
            var ran = new ArrayList<String>();
            var root = new Step_(null, "root", ran);
            root.setPendingCount(5);
            var a = new Step_(root, "a", ran);
            var b = new Step_(root, "b", ran);
            b.body = () -> root.helpComplete(1);
            a.fork();
            b.fork();
            new Step_(null, "other", ran).fork();
            root.helpComplete(3);
            root.quietlyComplete();
            ForkJoinTask.helpQuiesce();
            System.out.println("  " + ran.stream().sorted().toList());
        });
        inWorker("helpComplete of an inner node", false, () -> {
            var ran = new ArrayList<String>();
            var root = new Step_(null, "root", ran);
            var inner = new Step_(root, "inner", ran);
            inner.setPendingCount(1);
            new Step_(inner, "a", ran).fork();
            new Step_(inner, "b", ran).fork();
            inner.helpComplete(10);
            System.out.println("  " + ran + " " + inner.getPendingCount() + " " + inner.isDone());
        });
        inWorker("helpComplete of a task that is done", false, () -> {
            var ran = new ArrayList<String>();
            var root = three(ran);
            root.quietlyComplete();
            root.helpComplete(10);
            System.out.println("  " + ran);
        });
        for (String how : new String[] {"invoke", "join", "get", "quietlyInvoke", "quietlyJoin",
                "invokeAll", "pool.invoke"}) {
            try (var pool = new ForkJoinPool(1)) {
                pool.submit(() -> {
                    var ran = new ArrayList<String>();
                    var root = new Step_(null, "root", ran);
                    root.body = () -> {
                        root.addToPendingCount(3);
                        for (int i = 0; i < 3; i++) {
                            new Step_(root, "s" + i, ran).fork();
                        }
                    };
                    switch (how) {
                        case "invoke" -> root.invoke();
                        case "join" -> root.fork().join();
                        case "get" -> {
                            try {
                                root.fork().get();
                            } catch (InterruptedException | ExecutionException e) {
                                throw new AssertionError(e);
                            }
                        }
                        case "quietlyInvoke" -> root.quietlyInvoke();
                        case "quietlyJoin" -> root.fork().quietlyJoin();
                        case "invokeAll" -> ForkJoinTask.invokeAll(root, new Step_(null, "also", ran));
                        default -> pool.invoke(root);
                    }
                    System.out.println("worker " + how + " " + ran + " size=" + pool.getPoolSize()
                            + " done=" + root.isDone());
                }).get();
            }
        }
        // Each level waits inside the one above, on one worker.
        try (var pool = new ForkJoinPool(1)) {
            pool.submit(() -> {
                var ran = new ArrayList<String>();
                nested(40, ran);
                System.out.println("nested waits ran " + ran.size() + " size=" + pool.getPoolSize());
            }).get();
        }
    }

    static void longChain() throws Exception {
        try (var pool = new ForkJoinPool(1)) {
            pool.submit(() -> {
                var ran = new int[1];
                new Chain(null, 10_000, ran).invoke();
                System.out.println("a chain ran " + ran[0]);
            }).get();
        }
    }

    static void nested(int depth, List<String> ran) {
        var root = new Step_(null, "root", ran);
        root.body = () -> {
            root.addToPendingCount(1);
            var child = new Step_(root, "child", ran);
            if (depth > 0) {
                child.body = () -> nested(depth - 1, ran);
            }
            child.fork();
        };
        root.invoke();
    }

    /** Each task forks the next one below it, which is quick only if the chain is not walked. */
    static final class Chain extends CountedCompleter<Void> {
        final int left;
        final int[] ran;

        Chain(Chain parent, int left, int[] ran) {
            super(parent);
            this.left = left;
            this.ran = ran;
        }

        @Override
        public void compute() {
            ran[0]++;
            if (left > 0) {
                addToPendingCount(1);
                new Chain(this, left - 1, ran).fork();
            }
            tryComplete();
        }
    }

    static boolean interrupted() {
        return Thread.currentThread().isInterrupted();
    }

    /** A root of the leaves {@code a} and {@code b}, both forked; {@code b}, the newer, runs first. */
    static Step_ two(Runnable a, Runnable b) {
        var ran = new ArrayList<String>();
        var root = new Step_(null, "root", ran);
        root.setPendingCount(1);
        var first = new Step_(root, "a", ran);
        first.body = a;
        var second = new Step_(root, "b", ran);
        second.body = b;
        first.fork();
        second.fork();
        return root;
    }

    /** A helped task sees the status the waiter, or the task helped before it, left. */
    static void interruptsWhileHelping() throws Exception {
        for (String how : new String[] {"join", "quietlyJoin", "helpComplete", "get"}) {
            for (boolean bySubtask : new boolean[] {false, true}) {
                inWorker("interrupt " + how + (bySubtask ? " by a subtask" : " of the waiter"), false,
                        () -> {
                            var root = two(() -> System.out.println("  a sees " + interrupted()), () -> {
                                System.out.println("  b sees " + interrupted());
                                if (bySubtask) {
                                    Thread.currentThread().interrupt();
                                }
                            });
                            if (!bySubtask) {
                                Thread.currentThread().interrupt();
                            }
                            try {
                                switch (how) {
                                    case "join" -> root.join();
                                    case "quietlyJoin" -> root.quietlyJoin();
                                    case "helpComplete" -> root.helpComplete(10);
                                    default -> root.get();
                                }
                                System.out.println("  returned");
                            } catch (InterruptedException | ExecutionException e) {
                                System.out.println("  " + describe(e));
                            }
                            System.out.println("  after " + Thread.interrupted() + " " + root.isDone());
                        });
            }
        }
    }

    /** What the hook of a helped task throws comes out of the wait that helped, as it is. */
    static void hooksWhileHelping() throws Exception {
        for (String how : new String[] {"join", "quietlyJoin", "helpComplete", "get"}) {
            for (int at = 0; at < 3; at++) {
                int which = at;
                inWorker("hook " + which + " throws while " + how + " helps", false, () -> {
                    chain();
                    var other = new Node(m, "other");
                    m.setPendingCount(1);
                    (which == 0 ? r : which == 1 ? m : l).hookThrows = new RuntimeException("hook " + which);
                    l.body = () -> {
                        throw new Error("body");
                    };
                    other.fork();
                    l.fork();
                    try {
                        switch (how) {
                            case "join" -> r.join();
                            case "quietlyJoin" -> r.quietlyJoin();
                            case "helpComplete" -> r.helpComplete(10);
                            default -> r.get();
                        }
                        System.out.println("  returned");
                    } catch (Throwable t) {
                        System.out.println("  threw " + describe(t));
                    }
                    states();
                    System.out.println("  still queued " + ForkJoinTask.getQueuedTaskCount());
                    r.quietlyComplete();
                });
            }
        }
    }

    /** With every common worker busy, only the waiting thread can run what it waits for. */
    static void helpingFromOutside() {
        var common = ForkJoinPool.commonPool();
        int workers = common.getParallelism();
        for (String how : new String[] {"helpComplete", "join"}) {
            var release = new AtomicBoolean();
            var busy = new CountDownLatch(workers);
            var tasks = new ArrayList<ForkJoinTask<?>>();
            for (int i = 0; i < workers; i++) {
                tasks.add(common.submit(() -> {
                    busy.countDown();
                    while (!release.get()) {
                        Thread.onSpinWait();
                    }
                }));
            }
            try {
                busy.await();
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            var ran = new ArrayList<String>();
            var root = new Step_(null, "root", ran);
            root.setPendingCount(1);
            var main = Thread.currentThread();
            var a = new Step_(root, "a", ran);
            var b = new Step_(root, "b", ran);
            a.body = () -> System.out.println("  a on the caller " + (Thread.currentThread() == main));
            b.body = () -> System.out.println("  b on the caller " + (Thread.currentThread() == main));
            common.execute(a);
            common.execute(b);
            if (how.equals("join")) {
                root.join();
            } else {
                root.helpComplete(10);
            }
            System.out.println("outside " + how + " " + ran + " " + root.isDone());

            var interrupting = two(() -> System.out.println("  a sees " + interrupted()), () -> {
                System.out.println("  b sees " + interrupted());
                Thread.currentThread().interrupt();
            });
            if (how.equals("join")) {
                interrupting.join();
            } else {
                interrupting.helpComplete(10);
            }
            System.out.println("  after " + Thread.interrupted());

            chain();
            m.hookThrows = new RuntimeException("hook outside");
            l.body = () -> {
                throw new Error("body");
            };
            common.execute(l);
            try {
                if (how.equals("join")) {
                    r.join();
                } else {
                    r.helpComplete(10);
                }
            } catch (RuntimeException e) {
                System.out.println("  threw " + describe(e));
            }
            states();
            r.quietlyComplete();
            release.set(true);
            tasks.forEach(ForkJoinTask::join);
        }
    }

    static void acrossThreads() throws Exception {
        var handled = new LinkedBlockingQueue<Throwable>();
        var own = new ForkJoinPool(2, ForkJoinPool.defaultForkJoinWorkerThreadFactory,
                (thread, thrown) -> handled.add(thrown), false);
        for (ForkJoinPool pool : new ForkJoinPool[] {ForkJoinPool.commonPool(), own}) {
            var waiting = new Node(null, "waiting");
            var other = new Thread(() -> waiting.complete("from another thread"));
            other.start();
            System.out.println("  " + waiting.join());
            other.join();

            var cancelled = new Node(null, "cancelled");
            var canceller = new Thread(() -> cancelled.cancel(false));
            canceller.start();
            try {
                cancelled.join();
            } catch (CancellationException e) {
                System.out.println("  cancelled " + cancelled.isCancelled());
            }
            canceller.join();

            var ran = new ArrayList<String>();
            var early = new Step_(null, "early", ran);
            early.cancel(false);
            try {
                pool.invoke(early);
            } catch (CancellationException e) {
                System.out.println("  cancelled before it ran " + ran);
            }

            var midway = new Step_(null, "midway", ran);
            midway.body = () -> {
                midway.addToPendingCount(1);
                var child = new Step_(midway, "child", ran);
                child.body = () -> midway.cancel(false);
                child.fork();
            };
            try {
                pool.invoke(midway);
            } catch (CancellationException e) {
                System.out.println("  cancelled by its child " + midway.isCompletedAbnormally());
            }

            for (String where : new String[] {"a leaf", "onCompletion"}) {
                var reached = new CountDownLatch(1);
                var root = new Failing(null, 0, 8, where, reached);
                try {
                    pool.invoke(root);
                } catch (Throwable t) {
                    System.out.println("  " + where + ": " + describe(t));
                }
                System.out.println("    " + describe(root.getException()) + " " + root.state());
                reached.await();
                try {
                    root.get();
                } catch (ExecutionException e) {
                    System.out.println("    get " + describe(e.getCause()));
                }
            }
        }

        // What a hook throws in a worker goes to the pool's handler. The root is left forked,
        // so that no caller runs it here.
        var reached = new CountDownLatch(1);
        var root = new Failing(null, 0, 8, "the hook", reached);
        own.execute(root);
        System.out.println("  handled " + describe(handled.take()));
        System.out.println("    " + describe(root.getException()) + " " + root.state());
    }

    /** A tree over eight leaves in which one thing fails, on the way of leaf 5. */
    static final class Failing extends CountedCompleter<Void> {
        final int lo, hi;
        final String where;
        final CountDownLatch reached;

        Failing(Failing parent, int lo, int hi, String where, CountDownLatch reached) {
            super(parent);
            this.lo = lo;
            this.hi = hi;
            this.where = where;
            this.reached = reached;
        }

        @Override
        public void compute() {
            if (hi - lo > 1) {
                int mid = (lo + hi) >>> 1;
                setPendingCount(1);
                new Failing(this, mid, hi, where, reached).fork();
                new Failing(this, lo, mid, where, reached).compute();
                return;
            }
            if (lo == 5 && !where.equals("onCompletion")) {
                throw new IllegalStateException("leaf " + lo);
            }
            tryComplete();
        }

        @Override
        public void onCompletion(CountedCompleter<?> caller) {
            if (where.equals("onCompletion") && lo == 4 && hi == 6) {
                throw new IllegalStateException("completion of 4 to 6");
            }
        }

        @Override
        public boolean onExceptionalCompletion(Throwable ex, CountedCompleter<?> caller) {
            if (getCompleter() == null) {
                reached.countDown();
                // The root has already failed.
                if (where.equals("the hook")) {
                    throw new UnsupportedOperationException("hook of the root");
                }
            }
            return true;
        }
    }

    public static void main(String[] args) throws Exception {
        attempt("counts", CountedCompleterRules::counts);
        attempt("traversal", CountedCompleterRules::traversal);
        completing();
        failures();
        attempt("helping", CountedCompleterRules::helping);
        attempt("a long chain of forks", CountedCompleterRules::longChain);
        attempt("interrupts while helping", CountedCompleterRules::interruptsWhileHelping);
        attempt("hooks while helping", CountedCompleterRules::hooksWhileHelping);
        attempt("helping from outside", CountedCompleterRules::helpingFromOutside);
        attempt("across threads", CountedCompleterRules::acrossThreads);
    }
}
