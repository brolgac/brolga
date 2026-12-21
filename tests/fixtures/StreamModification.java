import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.*;

/**
 * An ArrayList changed during a stream throws ConcurrentModificationException where the JVM
 * does. lines, splitAsStream and results count by traversal.
 */
public class StreamModification {
    static void say(String s) { System.out.println(s); }

    static void section(String name, Runnable r) {
        say("== " + name);
        try { r.run(); } catch (RuntimeException e) { say("threw " + e.getClass().getName()); }
    }

    public static void main(String[] a) {
        section("modify then short-circuit", () -> { List<Integer> l = new ArrayList<>(List.of(1, 2, 3)); say("any " + l.stream().peek(x -> { if (x == 1) l.add(9); }).anyMatch(x -> x == 2)); });
        section("modify then throw", () -> { List<Integer> l = new ArrayList<>(List.of(1, 2, 3)); l.stream().forEach(x -> { if (x == 1) l.add(9); if (x == 2) throw new IllegalArgumentException(); }); });
        section("modify before sorted barrier", () -> { List<Integer> l = new ArrayList<>(List.of(2, 1)); l.stream().peek(x -> { if (x == 2) l.add(9); }).sorted().forEach(x -> say("each " + x)); });
        section("modify then limit stop", () -> { List<Integer> l = new ArrayList<>(List.of(1, 2, 3)); l.stream().peek(x -> { if (x == 1) l.add(9); }).limit(2).forEach(x -> say("each " + x)); say("done"); });
        section("remove during", () -> { List<Integer> l = new ArrayList<>(List.of(1, 2, 3)); l.stream().forEach(x -> { say("each " + x); if (x == 1) l.remove(2); }); });
        section("lines count", () -> say("count " + "a\nb".lines().peek(x -> say("peek " + x)).count()));
        section("split count", () -> say("count " + Pattern.compile(",").splitAsStream("a,b").peek(x -> say("peek " + x)).count()));
        section("results count", () -> say("count " + Pattern.compile("a").matcher("aa").results().peek(x -> say("peek")).count()));
        section("modify on the stopping element", () -> { List<Integer> l = new ArrayList<>(List.of(1, 2, 3)); say("first " + l.stream().peek(x -> l.add(9)).findFirst().get()); });
        section("modify on the last element", () -> { List<Integer> l = new ArrayList<>(List.of(1, 2)); say("any " + l.stream().peek(x -> { if (x == 2) l.add(9); }).anyMatch(x -> x == 5)); });
        section("sorted then limit zero", () -> say("list " + Stream.of(3, 1, 2).peek(x -> say("peek " + x)).sorted().limit(0).toList()));
        section("iterator modify", () -> { List<Integer> l = new ArrayList<>(List.of(1, 2, 3)); Iterator<Integer> it = l.stream().iterator(); say("next " + it.next()); l.add(9); say("next " + it.next()); });
    }
}
