import java.util.*;
import java.util.stream.*;

/** Which characteristics a collector reports, in what order, and that the set is unmodifiable. */
public class CollectorCharacteristics {
    public static void main(String[] args) {
        System.out.println(Collectors.toList().characteristics());
        System.out.println(Collectors.joining(",").characteristics());
        Collector<String, ?, List<String>> c = Collector.of(ArrayList::new, List::add, (a, b) -> a, Collector.Characteristics.UNORDERED, Collector.Characteristics.CONCURRENT, Collector.Characteristics.UNORDERED);
        System.out.println(c.characteristics() + " " + c.characteristics().size() + " " + c.characteristics().contains(Collector.Characteristics.IDENTITY_FINISH));
        try { c.characteristics().add(Collector.Characteristics.UNORDERED); } catch (UnsupportedOperationException e) { System.out.println("add throws"); }
        try { c.characteristics().clear(); } catch (UnsupportedOperationException e) { System.out.println("clear throws"); }
        try { Collector.of(ArrayList::new, List::add, (a, b) -> a, (Collector.Characteristics) null); } catch (NullPointerException e) { System.out.println("null throws"); }
    }
}
