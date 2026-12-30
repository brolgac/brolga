import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Which dependent runs when, where a race takes a stage out of a list, also the list that is being
 * worked through. Each line is the names of the stages in the order run, with the number of
 * dependents of the futures named where one is read.
 */
public class CompletionRemovalOrder {
    static final List<String> log = new ArrayList<>();

    static CompletableFuture<String> future() {
        return new CompletableFuture<>();
    }

    static void add(CompletableFuture<?> source, String name) {
        source.thenRun(() -> log.add(name));
    }

    static void count(String name, CompletableFuture<?> source) {
        log.add(name + "=" + source.getNumberOfDependents());
    }

    static void show(String what) {
        System.out.println(what + ": " + String.join(" ", log));
        log.clear();
    }

    /** The stage on the other source is the next in the list being worked through. */
    static void nextInLine() {
        for (boolean any : new boolean[] {false, true}) {
            var a = future();
            var b = future();
            add(a, "old");
            var result = any ? CompletableFuture.anyOf(a, b) : a.applyToEither(b, v -> (Object) v);
            add(result, "result1");
            add(result, "result2");
            a.thenRun(() -> {
                log.add("completes-b[");
                count("a", a);
                b.complete("b");
                count("a", a);
                log.add("]");
            });
            add(a, "new");
            a.complete("a");
            count("b", b);
            show("next in line, anyOf " + any);
        }
    }

    /** Both sources are one future, so both stages stand in one list. */
    static void oneFutureTwice() {
        for (int kind = 0; kind < 3; kind++) {
            var a = future();
            add(a, "old");
            CompletableFuture<?> result = switch (kind) {
                case 0 -> CompletableFuture.anyOf(a, a, a);
                case 1 -> a.applyToEither(a, v -> {
                    log.add("either");
                    count("a", a);
                    return v;
                });
                default -> a.runAfterEither(a, () -> log.add("run"));
            };
            add(result, "result1");
            add(result, "result2");
            add(a, "new");
            count("a", a);
            a.complete("a");
            count("a", a);
            show("one future twice " + kind);
        }
    }

    /** The sources are dependents of one future, whose list takes over theirs. */
    static void takenOver() {
        for (boolean first : new boolean[] {false, true}) {
            var root = future();
            var u = root.thenApply(v -> v);
            var w = root.thenApply(v -> v);
            add(u, "u-old");
            add(w, "w-old");
            var either = u.applyToEither(w, v -> {
                log.add("either");
                count("u", u);
                count("w", w);
                return v;
            });
            var any = CompletableFuture.anyOf(w, u);
            add(either, "either-dep");
            add(any, "any-dep");
            add(first ? u : w, "mid");
            add(u, "u-new");
            add(w, "w-new");
            root.complete("x");
            count("u", u);
            count("w", w);
            show("taken over " + first);
        }
    }

    /** A stage of the race completes the other source, and one settles the result itself. */
    static void fromInside() {
        var a = future();
        var b = future();
        add(a, "a-old");
        add(b, "b-old");
        var other = b;
        CompletableFuture<?>[] held = new CompletableFuture<?>[1];
        held[0] = a.applyToEither(b, v -> {
            log.add("either");
            count("b", other);
            other.complete("inside");
            count("b", other);
            return v;
        });
        add(held[0], "dep");
        add(a, "a-new");
        add(b, "b-new");
        a.complete("x");
        show("completes the other source");

        a = future();
        b = future();
        var c = future();
        var race = a.applyToEither(b, v -> v);
        add(race, "race-dep");
        var outer = CompletableFuture.anyOf(race, c);
        add(outer, "outer-dep");
        var source = b;
        add(a, "a-old");
        a.thenRun(() -> {
            log.add("cancels");
            race.cancel(false);
            count("b", source);
        });
        add(a, "a-new");
        a.complete("x");
        count("b", b);
        count("c", c);
        show("cancels the race");
    }

    public static void main(String[] args) {
        nextInLine();
        oneFutureTwice();
        takenOver();
        fromInside();
    }
}
