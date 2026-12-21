import java.util.*;
import java.util.function.*;
import java.util.stream.*;

/**
 * Stream.toList, Collectors.toUnmodifiableList and toUnmodifiableSet: what each rejects, what holds
 * nulls, which mutators throw, and what copyOf does with each result.
 */
public class UnmodifiableStreamResults {
    static void p(String label, Object v) { System.out.println(label + " " + v); }

    static void t(String label, Runnable r) {
        try { r.run(); System.out.println(label + " ok"); }
        catch (RuntimeException e) { System.out.println(label + " " + e.getClass().getName()); }
    }

    public static void main(String[] a) {
        List<String> tl = Stream.of("a", null, "b").toList();
        p("toList", tl);
        p("toList get1", tl.get(1));
        p("toList contains null", tl.contains(null));
        p("toList indexOf null", tl.indexOf(null));
        p("toList lastIndexOf null", tl.lastIndexOf(null));
        p("toList equals ArrayList", tl.equals(Arrays.asList("a", null, "b")));
        p("toList hashCode", tl.hashCode() == Arrays.asList("a", null, "b").hashCode());
        t("toList add", () -> tl.add("c"));
        t("toList set", () -> tl.set(0, "c"));
        t("toList remove", () -> tl.remove(0));
        t("toList clear", () -> tl.clear());
        t("toList sort", () -> tl.sort(null));
        t("toList iterator remove", () -> { Iterator<String> i = tl.iterator(); i.next(); i.remove(); });
        t("toList replaceAll", () -> tl.replaceAll(s -> s));
        t("toList copyOf", () -> List.copyOf(tl));
        List<String> tn = Stream.of("a", "b").toList();
        p("toList copyOf same", List.copyOf(tn) == tn);
        p("toList empty is of()", (Object) Stream.of().toList() == (Object) List.of());
        p("toList empty from list is of()", (Object) new ArrayList<String>().stream().toList() == (Object) List.of());
        p("toList subList", tl.subList(1, 3));
        t("toList subList add", () -> tl.subList(0, 1).add("x"));

        t("toUnmodifiableList null", () -> Stream.of("a", null).collect(Collectors.toUnmodifiableList()));
        List<String> ul = Stream.of("a", "b").collect(Collectors.toUnmodifiableList());
        p("toUnmodifiableList", ul);
        p("toUnmodifiableList copyOf same", List.copyOf(ul) == ul);
        p("toUnmodifiableList empty is of()", (Object) Stream.of().collect(Collectors.toUnmodifiableList()) == (Object) List.of());
        t("toUnmodifiableList add", () -> ul.add("c"));
        t("toUnmodifiableList contains null", () -> ul.contains(null));
        t("List.of contains null", () -> List.of("a").contains(null));
        t("List.of indexOf null", () -> List.of("a").indexOf(null));

        t("toUnmodifiableSet null", () -> Stream.of("a", null).collect(Collectors.toUnmodifiableSet()));
        Set<String> us = Stream.of("a", "b", "a").collect(Collectors.toUnmodifiableSet());
        p("toUnmodifiableSet size", us.size());
        p("toUnmodifiableSet has a b", us.contains("a") && us.contains("b"));
        p("toUnmodifiableSet copyOf same", Set.copyOf(us) == us);
        p("toUnmodifiableSet empty is of()", (Object) Stream.of().collect(Collectors.toUnmodifiableSet()) == (Object) Set.of());
        t("toUnmodifiableSet add", () -> us.add("c"));
        t("toUnmodifiableSet contains null", () -> us.contains(null));

        t("toList empty sort", () -> Stream.<String>of().toList().sort(null));
        t("toList empty replaceAll", () -> Stream.<String>of().toList().replaceAll(s -> s));
        t("toList one sort", () -> Stream.of("a").toList().sort(null));
        t("List.of() sort", () -> List.<String>of().sort(null));
        t("List.of() replaceAll", () -> List.<String>of().replaceAll(s -> s));
        t("List.of(a) sort", () -> List.of("a").sort(null));
        t("List.of(a,b) sort", () -> List.of("a", "b").sort(null));
        t("toList contains null", () -> System.out.print(Stream.of("a").toList().contains(null) + " "));
    }
}
