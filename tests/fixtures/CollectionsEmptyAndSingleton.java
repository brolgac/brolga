import java.util.*;

/**
 * Collections.emptyList, singletonList, emptySet, singleton, emptyMap and singletonMap with null
 * arguments, sort and replaceAll: these accept what the value-based collections reject.
 */
public class CollectionsEmptyAndSingleton {
    interface Body { Object run(); }

    static void t(String label, Body b) {
        try { System.out.println(label + " " + b.run()); }
        catch (RuntimeException e) { System.out.println(label + " " + e.getClass().getName()); }
    }

    public static void main(String[] a) {
        List<String> el = Collections.emptyList();
        List<String> sl = Collections.singletonList("a");
        List<String> sn = Collections.singletonList(null);
        Set<String> es = Collections.emptySet();
        Set<String> ss = Collections.singleton("a");
        Set<String> sns = Collections.singleton(null);
        Map<String, String> em = Collections.emptyMap();
        Map<String, String> sm = Collections.singletonMap("a", "b");
        t("emptyList contains null", () -> el.contains(null));
        t("emptyList indexOf null", () -> el.indexOf(null));
        t("emptyList lastIndexOf null", () -> el.lastIndexOf(null));
        t("emptyList containsAll null element", () -> el.containsAll(Arrays.asList((String) null)));
        t("emptyList sort", () -> { el.sort(null); return "done"; });
        t("emptyList replaceAll", () -> { el.replaceAll(s -> s); return "done"; });
        t("singletonList contains null", () -> sl.contains(null));
        t("singletonList indexOf null", () -> sl.indexOf(null));
        t("singletonList lastIndexOf null", () -> sl.lastIndexOf(null));
        t("singletonList sort", () -> { sl.sort(null); return sl; });
        t("singletonList replaceAll", () -> { sl.replaceAll(s -> s); return sl; });
        t("singletonList(null) get", () -> sn.get(0));
        t("singletonList(null) contains null", () -> sn.contains(null));
        t("singletonList(null) indexOf null", () -> sn.indexOf(null));
        t("singletonList(null) toString", () -> sn.toString());
        t("emptySet contains null", () -> es.contains(null));
        t("singleton contains null", () -> ss.contains(null));
        t("singleton(null) contains null", () -> sns.contains(null));
        t("singleton(null) size", () -> sns.size());
        t("emptyMap get null", () -> em.get(null));
        t("emptyMap containsKey null", () -> em.containsKey(null));
        t("emptyMap containsValue null", () -> em.containsValue(null));
        t("singletonMap get null", () -> sm.get(null));
        t("singletonMap containsKey null", () -> sm.containsKey(null));
        t("singletonMap containsValue null", () -> sm.containsValue(null));
        t("singletonMap(null,null) get null", () -> Collections.singletonMap(null, null).get(null));
        t("singletonMap(null,null) containsKey null", () -> Collections.singletonMap(null, null).containsKey(null));
        t("emptyList equals List.of()", () -> el.equals(List.of()));
        t("singletonList hashCode", () -> sl.hashCode() == List.of("a").hashCode());
    }
}
