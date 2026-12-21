import java.util.*;
import java.util.stream.*;

/** Which stream operations run, in what order, and how often. */
public class StreamLaziness {
    static void say(String s) { System.out.println(s); }

    static void section(String name, Runnable r) {
        say("== " + name);
        try { r.run(); } catch (RuntimeException e) { say("threw " + e.getClass().getName()); }
    }

    public static void main(String[] a) {
        section("map filter forEach", () -> Stream.of(1, 2, 3)
            .map(x -> { say("map " + x); return x * 10; })
            .filter(x -> { say("filter " + x); return x != 20; })
            .forEach(x -> say("each " + x)));
        section("map findFirst", () -> say("got " + Stream.of(1, 2, 3).map(x -> { say("map " + x); return x; }).findFirst().get()));
        section("no terminal", () -> { Stream<Integer> s = Stream.of(1, 2).peek(x -> say("peek " + x)).map(x -> { say("map " + x); return x; }); say("built"); });
        section("sorted barrier", () -> Stream.of(3, 1, 2)
            .peek(x -> say("before " + x)).sorted().peek(x -> say("after " + x)).forEach(x -> say("each " + x)));
        section("sorted findFirst", () -> say("got " + Stream.of(3, 1, 2).peek(x -> say("before " + x)).sorted().peek(x -> say("after " + x)).findFirst().get()));
        section("limit after sorted", () -> Stream.of(5, 4, 3, 2, 1).peek(x -> say("before " + x)).sorted().peek(x -> say("after " + x)).limit(2).forEach(x -> say("each " + x)));
        section("limit after map", () -> Stream.of(1, 2, 3, 4).map(x -> { say("map " + x); return x; }).limit(2).forEach(x -> say("each " + x)));
        section("limit 0", () -> say("count " + Stream.of(1, 2).peek(x -> say("peek " + x)).limit(0).toList().size()));
        section("peek anyMatch", () -> say("any " + Stream.of(1, 2, 3, 4).peek(x -> say("peek " + x)).anyMatch(x -> x == 2)));
        section("peek allMatch", () -> say("all " + Stream.of(1, 2, 3, 4).peek(x -> say("peek " + x)).allMatch(x -> x < 2)));
        section("peek noneMatch", () -> say("none " + Stream.of(1, 2, 3, 4).peek(x -> say("peek " + x)).noneMatch(x -> x == 3)));
        section("distinct", () -> Stream.of(1, 2, 1, 3, 2).peek(x -> say("before " + x)).distinct().forEach(x -> say("each " + x)));
        section("skip", () -> Stream.of(1, 2, 3, 4).peek(x -> say("before " + x)).skip(2).forEach(x -> say("each " + x)));
        section("flatMap findFirst", () -> say("got " + Stream.of(1, 2).flatMap(x -> { say("flat " + x); return Stream.of(x * 10, x * 10 + 1, x * 10 + 2).peek(y -> say("inner " + y)).onClose(() -> say("inner close " + x)); }).findFirst().get()));
        section("flatMap forEach", () -> Stream.of(1, 2).flatMap(x -> Stream.of(x, -x).onClose(() -> say("inner close " + x))).forEach(x -> say("each " + x)));
        section("iterate limit", () -> Stream.iterate(1, x -> { say("next " + x); return x + 1; }).limit(3).forEach(x -> say("each " + x)));
        section("iterate3", () -> Stream.iterate(1, x -> { say("has " + x); return x < 3; }, x -> { say("next " + x); return x + 1; }).forEach(x -> say("each " + x)));
        section("iterate findFirst filter", () -> say("got " + Stream.iterate(1, x -> x + 1).filter(x -> x > 3).findFirst().get()));
        section("generate limit", () -> { int[] n = {0}; Stream.generate(() -> { say("gen " + n[0]); return n[0]++; }).limit(2).forEach(x -> say("each " + x)); });
        section("range findFirst", () -> say("got " + IntStream.range(0, Integer.MAX_VALUE).filter(x -> x > 5).findFirst().getAsInt()));
        section("range sum", () -> say("sum " + IntStream.rangeClosed(1, 4).sum()));
        section("throw third", () -> Stream.of(1, 2, 3, 4).map(x -> { if (x == 3) throw new IllegalStateException("x3"); return x; }).forEach(x -> say("each " + x)));
        section("late binding", () -> { List<Integer> l = new ArrayList<>(List.of(1, 2)); Stream<Integer> s = l.stream(); l.add(3); say("count " + s.map(x -> x).toList()); });
        section("modify during", () -> { List<Integer> l = new ArrayList<>(List.of(1, 2, 3)); l.stream().forEach(x -> { say("each " + x); if (x == 1) l.add(9); }); say("done"); });
        section("modify during map toList", () -> { List<Integer> l = new ArrayList<>(List.of(1, 2, 3)); say("got " + l.stream().map(x -> { say("map " + x); if (x == 1) l.add(9); return x; }).toList()); });
        section("count map sized", () -> say("count " + Stream.of(1, 2, 3).map(x -> { say("map " + x); return x; }).count()));
        section("count peek sized", () -> say("count " + Stream.of(1, 2, 3).peek(x -> say("peek " + x)).count()));
        section("count filter", () -> say("count " + Stream.of(1, 2, 3).filter(x -> { say("filter " + x); return true; }).count()));
        section("count list map", () -> say("count " + new ArrayList<>(List.of(1, 2)).stream().map(x -> { say("map " + x); return x; }).count()));
        section("count iterate limit map", () -> say("count " + Stream.iterate(1, x -> x + 1).limit(3).map(x -> { say("map " + x); return x; }).count()));
        section("takeWhile", () -> Stream.of(1, 2, 3, 1).peek(x -> say("peek " + x)).takeWhile(x -> x < 3).forEach(x -> say("each " + x)));
        section("dropWhile", () -> Stream.of(1, 2, 3, 1).peek(x -> say("peek " + x)).dropWhile(x -> x < 2).forEach(x -> say("each " + x)));
        section("onClose", () -> { Stream<Integer> s = Stream.of(1).onClose(() -> say("close a")).onClose(() -> say("close b")); Stream<Integer> m = s.map(x -> x); m.close(); m.close(); say("closed twice"); });
        section("onClose throws", () -> Stream.of(1).onClose(() -> { throw new IllegalStateException("a"); }).onClose(() -> say("close b")).close());
        section("reduce", () -> say("r " + Stream.of(1, 2, 3).reduce(0, (p, q) -> { say("acc " + p + " " + q); return p + q; })));
        section("min max", () -> say("min " + Stream.of(3, 1, 2).min(Comparator.naturalOrder()).get() + " max " + Stream.of(3, 1, 2).max(Comparator.naturalOrder()).get()));
        section("sorted cce", () -> { Stream<Object> s = Stream.of(new Object(), new Object()).sorted(); say("built"); s.toList(); });
        section("findFirst null", () -> Stream.of((Object) null).findFirst());
        section("mapToInt sum", () -> say("sum " + Stream.of("a", "bb").mapToInt(x -> { say("len " + x); return x.length(); }).sum()));
        section("boxed", () -> say("boxed " + IntStream.range(0, 3).boxed().toList()));
        section("parallel", () -> { Stream<Integer> s = Stream.of(1, 2, 3).parallel(); say("isParallel " + s.isParallel()); say("seq " + s.sequential().isParallel()); });
        section("flatMap iterator", () -> say("next " + Stream.of(1).flatMap(x -> Stream.of(1, 2, 3).peek(y -> say("inner " + y))).iterator().next()));
        section("flatMap limit iterator", () -> say("next " + Stream.of(1).flatMap(x -> Stream.of(1, 2, 3).peek(y -> say("inner " + y))).limit(2).iterator().next()));
        section("concat iterator", () -> say("next " + Stream.concat(Stream.of(1, 2).peek(y -> say("a " + y)), Stream.of(3).peek(y -> say("b " + y))).iterator().next()));
        section("concat limit", () -> say("got " + Stream.concat(Stream.of(1, 2).peek(y -> say("a " + y)), Stream.of(3, 4).peek(y -> say("b " + y))).limit(3).toList()));
        section("iterator", () -> { Iterator<Integer> it = Stream.of(1, 2).peek(x -> say("peek " + x)).iterator(); say("got iterator"); say("next " + it.next()); });
    }
}
