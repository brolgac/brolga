import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

/** Which dependent of a future runs when. Each line is the names of the stages in the order run. */
public class CompletionOrder {
    /**
     * The length of the long chains, far past what completing by recursion could take on the
     * stack. A test that collects on every allocation sets it lower, since a run's time then grows
     * with the square of the length.
     */
    static final int CHAIN =
            Integer.parseInt(System.getenv().getOrDefault("CHAIN_LENGTH", "100000"));

    static final List<String> log = new ArrayList<>();
    static final ArrayDeque<Runnable> tasks = new ArrayDeque<>();
    /** Runs nothing until {@link #drain}, which marks where each task starts. */
    static final Executor later = tasks::add;
    static final Executor direct = Runnable::run;

    static CompletableFuture<String> future() {
        return new CompletableFuture<>();
    }

    static CompletableFuture<String> add(CompletableFuture<String> source, String name) {
        return source.thenApply(value -> {
            log.add(name);
            return value;
        });
    }

    static CompletableFuture<String> async(CompletableFuture<String> source, String name, Executor on) {
        return source.thenApplyAsync(value -> {
            log.add(name);
            return value;
        }, on);
    }

    static void kids(CompletableFuture<?> source, String name) {
        source.thenRun(() -> log.add(name + "1"));
        source.thenRun(() -> log.add(name + "2"));
    }

    static void drain() {
        Runnable task;
        while ((task = tasks.poll()) != null) {
            log.add("|");
            task.run();
        }
    }

    static void show(String what) {
        System.out.println(what + ": " + String.join(" ", log));
        log.clear();
    }

    static void trees() {
        var f = future();
        for (String name : new String[] {"A", "B", "C", "D"}) {
            add(f, name);
        }
        f.complete("x");
        show("flat");

        f = future();
        var a = add(f, "A");
        var b = add(f, "B");
        var c = add(f, "C");
        var a1 = add(a, "A1");
        var a2 = add(a, "A2");
        add(a, "A3");
        var b1 = add(b, "B1");
        add(b, "B2");
        add(c, "C1");
        add(a1, "A11");
        add(a1, "A12");
        add(a2, "A21");
        add(add(b1, "B11"), "B111");
        f.complete("x");
        show("tree");

        for (int at = 0; at < 3; at++) {
            var source = future();
            var other = future();
            kids(add(other, "G"), "G.");
            add(other, "H");
            for (int i = 0; i < 3; i++) {
                String name = "F" + i;
                boolean completes = i == at;
                var stage = source.thenApply(value -> {
                    log.add(name);
                    if (completes) {
                        other.complete("y");
                        log.add(name + "-done");
                    }
                    return value;
                });
                kids(stage, name + ".");
            }
            source.complete("x");
            show("completed inside F" + at);
        }
    }

    static void addedLate() {
        var f = future();
        var source = f;
        add(f, "A");
        f.thenRun(() -> {
            log.add("B");
            add(source, "added-to-source");
            log.add("B-done");
        });
        add(f, "C");
        f.complete("x");
        add(f, "after");
        show("added while running");

        f = future();
        var older = add(f, "old");
        f.thenRun(() -> {
            log.add("adder");
            add(older, "old-child");
        });
        f.complete("x");
        show("added to an older sibling");
    }

    static void failures() {
        var f = future();
        var a = add(f, "skipped");
        a.exceptionally(t -> {
            log.add("A-first");
            return "";
        });
        a.exceptionally(t -> {
            log.add("A-second");
            return "";
        });
        add(f, "skipped").exceptionally(t -> {
            log.add("B");
            return "";
        });
        f.whenComplete((value, thrown) -> log.add("when"));
        f.completeExceptionally(new RuntimeException());
        show("failure");

        f = future();
        add(f, "A");
        f.thenRun(() -> {
            throw new IllegalStateException();
        });
        add(f, "B");
        f.complete("x");
        show("a stage that throws");
    }

    static void asyncStages() {
        var f = future();
        for (String name : new String[] {"A", "B", "C"}) {
            kids(async(f, name, later), name + ".");
        }
        f.complete("x");
        log.add("submitted");
        drain();
        show("async");

        f = future();
        var a = add(f, "A");
        async(a, "A1", later);
        async(a, "A2", later);
        add(a, "A3");
        var b = async(f, "B", later);
        add(b, "B1");
        add(b, "B2");
        async(b, "B3", later);
        f.complete("x");
        log.add("submitted");
        drain();
        show("async and not");

        kids(CompletableFuture.supplyAsync(() -> "v", later), "S.");
        drain();
        show("supplyAsync");

        f = future();
        var top = add(f, "T");
        kids(async(top, "A", direct), "A.");
        add(top, "U");
        f.complete("x");
        show("direct executor");
    }

    static void multiple() {
        for (int count = 1; count <= 3; count++) {
            for (int last = 0; last < count; last++) {
                List<CompletableFuture<String>> sources = new ArrayList<>();
                for (int i = 0; i < count; i++) {
                    sources.add(future());
                }
                add(sources.get(last), "old");
                kids(CompletableFuture.allOf(sources.toArray(new CompletableFuture<?>[0])), "all");
                add(sources.get(last), "new");
                for (int i = 0; i < count; i++) {
                    if (i != last) {
                        sources.get(i).complete("x");
                    }
                }
                sources.get(last).complete("x");
                show("allOf " + count + " last " + last);
            }
        }
        for (int first = 0; first < 3; first++) {
            var one = future();
            var two = future();
            add(one, "old");
            var any = CompletableFuture.anyOf(first == 0 ? one : two, first == 0 ? two : one);
            kids(any, "any");
            add(one, "new");
            one.complete("x");
            show("anyOf " + first);
        }
        for (int second = 0; second < 2; second++) {
            var left = future();
            var right = future();
            var target = second == 0 ? left : right;
            var other = second == 0 ? right : left;
            add(target, "old");
            kids(left.thenCombine(right, (l, r) -> {
                log.add("combine");
                return l;
            }), "c");
            add(target, "new");
            other.complete("x");
            target.complete("x");
            show("combine, second " + second);
        }

        var root = future();
        var u = add(root, "u");
        var v = add(root, "v");
        kids(u.thenCombine(v, (g, h) -> {
            log.add("both");
            return g;
        }), "both");
        kids(u.applyToEither(v, g -> {
            log.add("either");
            return g;
        }), "either");
        add(u, "u-after");
        add(v, "v-after");
        root.complete("x");
        show("sources that are siblings");

        // Another source completes before this one's registration has had its turn.
        for (int first = 0; first < 2; first++) {
            var left = future();
            var right = future();
            var mine = first == 0 ? left : right;
            var theirs = first == 0 ? right : left;
            add(mine, "old");
            kids(left.thenCombine(right, (l, r) -> {
                log.add("combine");
                return l;
            }), "c");
            CompletableFuture.allOf(left, right).thenRun(() -> log.add("all"));
            left.applyToEither(right, taken -> taken).thenAccept(taken -> log.add("either=" + taken));
            CompletableFuture.anyOf(left, right).thenAccept(taken -> log.add("any=" + taken));
            mine.thenRun(() -> {
                log.add("[");
                theirs.complete(theirs == left ? "left" : "right");
                log.add("]");
            });
            mine.complete(mine == left ? "left" : "right");
            show("other source first " + first);
        }

        var done = CompletableFuture.completedFuture("done-left");
        var also = CompletableFuture.completedFuture("done-right");
        done.applyToEither(also, taken -> taken).thenAccept(taken -> log.add(taken));
        also.applyToEither(done, taken -> taken).thenAccept(taken -> log.add(taken));
        CompletableFuture.anyOf(also, done).thenAccept(taken -> log.add("any=" + taken));
        show("both done");

        var l = future();
        var r = future();
        var all = CompletableFuture.allOf(l, r);
        var combined = l.thenCombine(r, (x, y) -> x);
        r.completeExceptionally(new Error("right"));
        log.add("early " + all.isDone() + " " + combined.isDone());
        l.completeExceptionally(new Error("left"));
        all.exceptionally(t -> {
            log.add("all " + t.getCause().getMessage());
            return null;
        });
        combined.exceptionally(t -> {
            log.add("combine " + t.getCause().getMessage());
            return null;
        });
        show("two failures");
    }

    static void composed() {
        for (int older = 0; older <= 2; older++) {
            for (int newer = 0; newer <= 2; newer++) {
                var inner = future();
                var source = future();
                for (int i = 0; i < older; i++) {
                    add(inner, "o" + i);
                }
                kids(source.thenCompose(value -> inner), "C");
                source.complete("x");
                for (int i = 0; i < newer; i++) {
                    add(inner, "n" + i);
                }
                inner.complete("y");
                show("compose " + older + " older " + newer + " newer");
            }
        }
        var inner = future();
        add(inner, "older");
        var source = future();
        kids(source.thenCompose(value -> inner), "C");
        add(inner, "newer-but-before-fn");
        source.complete("x");
        inner.complete("y");
        show("compose, registered when fn runs");

        var f = future();
        var stage = add(f, "before").thenCompose(value -> {
            log.add("fn");
            return CompletableFuture.completedFuture(value);
        });
        kids(stage, "comp");
        add(f, "sibling");
        f.complete("x");
        show("compose with a done inner");
    }

    /** Calls {@code call} on a future from one of its own stages, while others still wait. */
    static void poke(String what, Consumer<CompletableFuture<String>> call) {
        var f = future();
        var source = f;
        add(f, "A");
        add(f, "B");
        f.thenRun(() -> {
            log.add("in");
            call.accept(source);
            log.add("out");
        });
        f.complete("x");
        show(what + " at the top, dependents " + f.getNumberOfDependents());

        f = future();
        var middle = f.thenApply(value -> value);
        middle.thenRun(() -> {
            log.add("in");
            call.accept(middle);
            log.add("out");
        });
        add(middle, "A");
        add(middle, "B");
        f.complete("x");
        show(what + " further down");
    }

    static void pokes() {
        poke("complete", g -> log.add("" + g.complete("z")));
        poke("completeExceptionally", g -> log.add("" + g.completeExceptionally(new Error())));
        poke("cancel", g -> log.add("" + g.cancel(true)));
        poke("obtrude", g -> g.obtrudeValue("o"));
        poke("join", g -> g.join());
        poke("getNow", g -> g.getNow(null));
        poke("orTimeout", g -> g.orTimeout(1, TimeUnit.HOURS));
        poke("thenRun", g -> g.thenRun(() -> log.add("added")));
    }

    static String tryGet(CompletableFuture<?> f) {
        try {
            f.get(20, TimeUnit.MILLISECONDS);
            return "got";
        } catch (TimeoutException e) {
            return "timed-out";
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    static void joins() {
        var f = future();
        var older = add(f, "older");
        f.thenRun(() -> log.add("newer " + tryGet(older)));
        f.complete("x");
        show("newer waits for older");

        f = future();
        CompletableFuture<?>[] held = new CompletableFuture<?>[1];
        f.thenRun(() -> log.add("older " + tryGet(held[0])));
        held[0] = add(f, "newer");
        f.complete("x");
        show("older waits for newer");

        f = future();
        var middle = f.thenApply(value -> value);
        var first = add(middle, "older");
        middle.thenRun(() -> log.add("newer " + tryGet(first)));
        f.complete("x");
        show("further down, newer waits for older");

        f = future();
        var lower = f.thenApply(value -> value);
        CompletableFuture<?>[] second = new CompletableFuture<?>[1];
        lower.thenRun(() -> log.add("older " + tryGet(second[0])));
        second[0] = add(lower, "newer");
        f.complete("x");
        show("further down, older waits for newer");
    }

    /** A thread that loses the race to complete runs what the winner has not run yet. */
    static void secondCompleter() throws InterruptedException {
        var f = future();
        add(f, "A");
        add(f, "B");
        var entered = new CountDownLatchLike();
        var release = new CountDownLatchLike();
        f.thenRun(() -> {
            entered.open();
            release.await();
            log.add("held");
        });
        Thread winner = new Thread(() -> f.complete("x"));
        winner.start();
        entered.await();
        log.add("lost " + f.complete("y"));
        release.open();
        winner.join();
        show("second completer");
    }

    static final class CountDownLatchLike {
        private boolean open;

        synchronized void open() {
            open = true;
            notifyAll();
        }

        synchronized void await() {
            while (!open) {
                try {
                    wait();
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            }
        }
    }

    static void deep() {
        var head = new CompletableFuture<Integer>();
        CompletableFuture<Integer> tail = head;
        for (int i = 0; i < CHAIN; i++) {
            tail = tail.thenApply(n -> n + 1);
        }
        head.complete(0);
        System.out.println("chain " + tail.join());

        var wide = new CompletableFuture<Integer>();
        var middle = wide.thenApply(n -> n);
        var seen = new ArrayList<Integer>();
        for (int i = 0; i < CHAIN; i++) {
            int number = i;
            middle.thenRun(() -> seen.add(number));
        }
        wide.complete(0);
        System.out.println(
                "further down " + seen.get(0) + " " + seen.get(1) + " " + seen.get(CHAIN - 1));
    }

    public static void main(String[] args) throws Exception {
        trees();
        addedLate();
        failures();
        asyncStages();
        multiple();
        composed();
        pokes();
        joins();
        secondCompleter();
        deep();
    }
}
