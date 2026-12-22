import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

/** Uses Collections and sorted sets, but none of the empty sorted collections. */
public class CollectionsWithoutSortedEmpties {
    public static void main(String[] args) {
        List<String> none = Collections.emptyList();
        TreeSet<String> sorted = new TreeSet<>(Collections.unmodifiableSet(Collections.singleton("a")));
        System.out.println(none + " " + sorted + " " + Collections.emptySet() + " " + Collections.emptyMap());
    }
}
